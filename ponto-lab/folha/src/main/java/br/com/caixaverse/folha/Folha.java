package br.com.caixaverse.folha;

import br.com.caixaverse.infra.*;
import io.quarkus.runtime.Startup;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Response;
import java.util.*;
import static br.com.caixaverse.infra.Http.*;

@Startup
@ApplicationScoped
@Path("/")
@Consumes("application/json")
@Produces("application/json")
public class Folha {
    @Inject Banco banco;

    // O adaptador recebe os totais do fechamento. O sistema de folha real é externo.
    public record Lancamento(String matricula, String data, int versaoEscala,
                            Integer previstos, Integer trabalhados, Integer saldo) {}

    @PostConstruct void iniciar() {
        banco.criar("""
            CREATE TABLE IF NOT EXISTS lancamento (
              matricula VARCHAR, dia VARCHAR, versao INT, previstos INT, trabalhados INT, saldo INT,
              PRIMARY KEY(matricula,dia))
            """);
    }

    @POST @Path("eventos")
    public Response receber(Evento evento) {
        exigir(evento != null && "ApuracaoFechada".equals(evento.tipo()), 400, "Evento incompatível");
        return banco.tx(tx -> {
            boolean novo = evento.consumir(tx, () -> {
                Lancamento l = evento.ler(Lancamento.class);
                validarChave(l.matricula(), l.data());
                exigir(l.versaoEscala() > 0 && l.previstos() != null && l.trabalhados() != null
                        && l.saldo() != null && l.previstos() > 0 && l.trabalhados() > 0
                        && l.trabalhados() - l.previstos() == l.saldo(), 400, "Totais inválidos");

                // Mesmo que um produtor gere outro eventId, a linha de negócio continua única.
                var anterior = buscar(tx, l.matricula(), l.data());
                if (anterior.isPresent()) {
                    exigir(anterior.get().equals(l), 409, "Lançamento divergente. Requer revisão");
                    return;
                }
                tx.executar("INSERT INTO lancamento VALUES (?, ?, ?, ?, ?, ?)", l.matricula(), l.data(),
                        l.versaoEscala(), l.previstos(), l.trabalhados(), l.saldo());
            });
            return resposta(200, Map.of("novo", novo));
        });
    }

    @GET @Path("lancamentos/{matricula}/{data}")
    public Lancamento consultar(@PathParam("matricula") String matricula, @PathParam("data") String data) {
        validarChave(matricula, data);
        return banco.tx(tx -> buscar(tx, matricula, data).orElseThrow(NotFoundException::new));
    }

    private Optional<Lancamento> buscar(Banco.Tx tx, String matricula, String data) throws java.sql.SQLException {
        return tx.primeiro("SELECT versao,previstos,trabalhados,saldo FROM lancamento WHERE matricula=? AND dia=?",
                r -> new Lancamento(matricula, data, r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4)),
                matricula, data);
    }
}
