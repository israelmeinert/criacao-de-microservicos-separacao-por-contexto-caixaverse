package br.com.caixaverse.apuracao;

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
public class Apuracao {
    @Inject Banco banco;

    // Contratos de leitura locais. Aqui a escala é uma carga prevista e a batida, um minuto do dia.
    public record EscalaPublicada(String matricula, String data, int versao, int previstos) {}
    public record BatidaRegistrada(String batidaId, String matricula, String data, String hora) {}
    public record Fechar(String matricula, String data, int versaoEscala, int batidasEsperadas) {}
    public record ApuracaoFechada(String matricula, String data, int versaoEscala,
                                  int previstos, int trabalhados, int saldo) {}

    @PostConstruct void iniciar() {
        banco.criar("""
            CREATE TABLE IF NOT EXISTS carga (
              matricula VARCHAR, dia VARCHAR, versao INT, previstos INT,
              PRIMARY KEY(matricula,dia,versao))
            """, """
            CREATE TABLE IF NOT EXISTS marca (
              batida_id VARCHAR PRIMARY KEY, matricula VARCHAR, dia VARCHAR, minuto INT)
            """, """
            CREATE TABLE IF NOT EXISTS fechamento (
              matricula VARCHAR, dia VARCHAR, versao INT, previstos INT, trabalhados INT, saldo INT,
              PRIMARY KEY(matricula,dia))
            """);
    }

    @POST @Path("eventos")
    public Response consumir(Evento evento) {
        exigir(evento != null, 400, "Evento ausente");
        return banco.tx(tx -> {
            boolean novo = evento.consumir(tx, () -> {
                switch (evento.tipo()) {
                    case "EscalaPublicada" -> projetar(tx, evento.ler(EscalaPublicada.class));
                    case "BatidaRegistrada" -> projetar(tx, evento.ler(BatidaRegistrada.class));
                    default -> exigir(false, 400, "Tipo desconhecido");
                }
            });
            return resposta(200, Map.of("novo", novo));
        });
    }

    private void projetar(Banco.Tx tx, EscalaPublicada e) throws java.sql.SQLException {
        validarChave(e.matricula(), e.data());
        exigir(e.versao() > 0 && e.previstos() > 0 && e.previstos() < 1440, 400, "Carga inválida");
        var atual = tx.primeiro("SELECT previstos FROM carga WHERE matricula=? AND dia=? AND versao=?",
                r -> r.getInt(1), e.matricula(), e.data(), e.versao());
        if (atual.isPresent()) {
            exigir(atual.get() == e.previstos(), 409, "Divergência na versão da escala");
            return;
        }
        tx.executar("INSERT INTO carga VALUES (?, ?, ?, ?)", e.matricula(), e.data(), e.versao(), e.previstos());
    }

    private void projetar(Banco.Tx tx, BatidaRegistrada b) throws java.sql.SQLException {
        validarChave(b.matricula(), b.data());
        exigir(b.batidaId() != null && !b.batidaId().isBlank(), 400, "Batida sem ID");
        int minuto = minuto(b.hora());
        var atual = tx.primeiro("SELECT matricula,dia,minuto FROM marca WHERE batida_id=?",
                r -> b.matricula().equals(r.getString(1)) && b.data().equals(r.getString(2))
                        && minuto == r.getInt(3), b.batidaId());
        if (atual.isPresent()) {
            exigir(atual.get(), 409, "Outra marcação para o mesmo ID");
            return;
        }
        tx.executar("INSERT INTO marca VALUES (?, ?, ?, ?)", b.batidaId(), b.matricula(), b.data(), minuto);
    }

    @GET @Path("espelhos/{matricula}/{data}")
    public Espelho consultar(@PathParam("matricula") String matricula, @PathParam("data") String data) {
        validarChave(matricula, data);
        return banco.tx(tx -> espelho(tx, matricula, data));
    }

    private Espelho espelho(Banco.Tx tx, String matricula, String data) throws java.sql.SQLException {
        // A maior versão prevalece mesmo que o evento v1 seja reentregue depois de v2.
        var carga = tx.primeiro("""
            SELECT versao,previstos FROM carga WHERE matricula=? AND dia=? ORDER BY versao DESC LIMIT 1
            """, r -> new EscalaPublicada(matricula, data, r.getInt(1), r.getInt(2)), matricula, data);
        var marcas = tx.listar("SELECT minuto FROM marca WHERE matricula=? AND dia=?",
                r -> r.getInt(1), matricula, data);
        var fechada = tx.primeiro("SELECT versao FROM fechamento WHERE matricula=? AND dia=?",
                r -> r.getInt(1), matricula, data);
        return Espelho.calcular(carga.map(EscalaPublicada::versao).orElse(0),
                carga.map(EscalaPublicada::previstos).orElse(null), marcas, fechada.orElse(null));
    }

    @POST @Path("fechamentos")
    public Response fechar(Fechar pedido) {
        exigir(pedido != null, 400, "Informe os dados do fechamento");
        validarChave(pedido.matricula(), pedido.data());
        return banco.tx(tx -> {
            var e = espelho(tx, pedido.matricula(), pedido.data());
            exigir(e.status().equals("PRONTO") || e.status().equals("FECHADO"), 409, e.status());
            exigir(e.versaoEscala() == pedido.versaoEscala() && e.quantidadeBatidas() == pedido.batidasEsperadas(),
                    409, "Versão ou quantidade divergente");
            var foto = new ApuracaoFechada(pedido.matricula(), pedido.data(), e.versaoEscala(),
                    e.previstos(), e.trabalhados(), e.saldo());
            if (e.status().equals("FECHADO")) return resposta(200, foto);

            tx.executar("INSERT INTO fechamento VALUES (?, ?, ?, ?, ?, ?)", foto.matricula(), foto.data(),
                    foto.versaoEscala(), foto.previstos(), foto.trabalhados(), foto.saldo());
            Evento.publicar(tx, "ApuracaoFechada", foto);
            return resposta(201, foto);
        });
    }
}
