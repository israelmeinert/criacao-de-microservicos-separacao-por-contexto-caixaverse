package br.com.caixaverse.planejamento;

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
public class Planejamento {
    @Inject Banco banco;

    public record Escala(String matricula, String data, int versao, List<String> horarios) {
        int previstos() {
            exigir(horarios != null && horarios.size() == 4, 400, "Informe dois períodos");
            var h = horarios.stream().mapToInt(Http::minuto).toArray();
            exigir(h[0] < h[1] && h[1] < h[2] && h[2] < h[3], 400, "Confira a ordem dos horários");
            return h[1] - h[0] + h[3] - h[2];
        }
    }

    // Apuração precisa da carga prevista, não de uma cópia do cadastro de escala.
    public record EscalaPublicada(String matricula, String data, int versao, int previstos) {}

    @PostConstruct void iniciar() {
        banco.criar("""
            CREATE TABLE IF NOT EXISTS escala (
              matricula VARCHAR, dia VARCHAR, versao INT, horarios VARCHAR,
              PRIMARY KEY(matricula,dia,versao))
            """);
    }

    @POST @Path("escalas")
    public Response publicar(Escala e) {
        exigir(e != null, 400, "Informe uma escala");
        validarChave(e.matricula(), e.data());
        int previstos = e.previstos();
        String horarios = String.join(",", e.horarios());
        var evento = new EscalaPublicada(e.matricula(), e.data(), e.versao(), previstos);
        return banco.tx(tx -> {
            var anterior = tx.primeiro("SELECT horarios FROM escala WHERE matricula=? AND dia=? AND versao=?",
                    r -> r.getString(1), e.matricula(), e.data(), e.versao());
            if (anterior.isPresent()) {
                exigir(anterior.get().equals(horarios), 409, "Versão já publicada com outro horário");
                return resposta(200, evento);
            }
            int ultima = tx.primeiro("SELECT MAX(versao) FROM escala WHERE matricula=? AND dia=?",
                    r -> r.getInt(1), e.matricula(), e.data()).orElse(0);
            exigir(e.versao() == ultima + 1, 409, "A próxima versão deve ser " + (ultima + 1));
            tx.executar("INSERT INTO escala VALUES (?, ?, ?, ?)", e.matricula(), e.data(), e.versao(), horarios);
            Evento.publicar(tx, "EscalaPublicada", evento);
            return resposta(201, evento);
        });
    }
}
