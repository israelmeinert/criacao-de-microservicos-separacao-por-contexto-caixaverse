package br.com.caixaverse.infra;

import io.quarkus.runtime.Startup;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.*;

@Startup
@ApplicationScoped
@Path("/outbox")
public class Relay {
    private static final Logger LOG = Logger.getLogger(Relay.class);
    @Inject Banco banco;
    @ConfigProperty(name = "lab.destino") Optional<String> destino;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    private final HttpClient cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    record Mensagem(String id, String corpo, int falhas) {}
    public record Resumo(int pendentes, int entregues, int erros, int falhas) {}

    @PostConstruct
    void iniciar() {
        banco.criar("""
            CREATE TABLE IF NOT EXISTS outbox (
              seq BIGINT GENERATED ALWAYS AS IDENTITY, event_id VARCHAR PRIMARY KEY, corpo CLOB,
              estado VARCHAR DEFAULT 'PENDENTE', falhas INT DEFAULT 0, proxima BIGINT DEFAULT 0)
            """, "CREATE TABLE IF NOT EXISTS inbox (event_id VARCHAR PRIMARY KEY, corpo CLOB)");
        if (destino.isPresent()) executor.scheduleWithFixedDelay(this::enviar, 200, 200, TimeUnit.MILLISECONDS);
    }

    @PreDestroy void parar() { executor.shutdownNow(); }

    @GET @Produces("application/json")
    public Resumo resumo() {
        return banco.tx(tx -> tx.primeiro("""
            SELECT COUNT(CASE WHEN estado='PENDENTE' THEN 1 END),
                   COUNT(CASE WHEN estado='ENTREGUE' THEN 1 END),
                   COUNT(CASE WHEN estado='ERRO' THEN 1 END), COALESCE(SUM(falhas),0)
            FROM outbox
            """, r -> new Resumo(r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4))).orElseThrow());
    }

    private void enviar() {
        try {
            var proxima = banco.tx(tx -> tx.primeiro("""
                SELECT event_id,corpo,falhas FROM outbox
                WHERE estado='PENDENTE' AND proxima<=? ORDER BY seq LIMIT 1
                """, r -> new Mensagem(r.getString(1), r.getString(2), r.getInt(3)), System.currentTimeMillis()));
            if (proxima.isEmpty()) return;
            var msg = proxima.get();
            int codigo = postar(msg);
            boolean sucesso = codigo >= 200 && codigo < 300;
            boolean transitorio = codigo == 0 || codigo == 408 || codigo == 429 || codigo >= 500;
            String estado = sucesso ? "ENTREGUE" : transitorio ? "PENDENTE" : "ERRO";
            long atraso = 500L << Math.min(4, msg.falhas()); // 0,5 s até 8 s
            banco.tx(tx -> {
                tx.executar("UPDATE outbox SET estado=?,falhas=?,proxima=? WHERE event_id=?",
                        estado, msg.falhas() + (sucesso ? 0 : 1), System.currentTimeMillis() + atraso, msg.id());
                return null;
            });
            LOG.infof("eventId=%s HTTP=%d estado=%s", msg.id(), codigo, estado);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOG.error("Falha no relay", e);
        }
    }

    private int postar(Mensagem msg) throws InterruptedException {
        var pedido = HttpRequest.newBuilder(URI.create(destino.orElseThrow()))
                .timeout(Duration.ofSeconds(2)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(msg.corpo())).build();
        try { return cliente.send(pedido, HttpResponse.BodyHandlers.discarding()).statusCode(); }
        catch (IOException semResposta) { return 0; }
    }
}
