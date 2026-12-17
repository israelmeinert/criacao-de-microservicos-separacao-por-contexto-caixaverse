package br.com.caixaverse.registro;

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
public class Registro {
    @Inject Banco banco;

    public record Batida(String batidaId, String matricula, String data, String hora) {}

    @PostConstruct void iniciar() {
        banco.criar("""
            CREATE TABLE IF NOT EXISTS batida (
              batida_id VARCHAR PRIMARY KEY, matricula VARCHAR, dia VARCHAR, hora VARCHAR)
            """);
    }

    @POST @Path("batidas")
    public Response registrar(Batida b) {
        exigir(b != null, 400, "Informe uma batida");
        validarChave(b.matricula(), b.data());
        exigir(b.batidaId() != null && b.batidaId().matches("[A-Za-z0-9_-]{1,100}"), 400, "batidaId inválido");
        minuto(b.hora());

        return banco.tx(tx -> {
            var anterior = tx.primeiro("SELECT matricula,dia,hora FROM batida WHERE batida_id=?",
                    r -> new Batida(b.batidaId(), r.getString(1), r.getString(2), r.getString(3)), b.batidaId());
            if (anterior.isPresent()) {
                exigir(anterior.get().equals(b), 409, "batidaId reutilizado com dados diferentes");
                return resposta(200, b);
            }

            // Sem consultar a escala, calcular o saldo ou aguardar a Folha.
            tx.executar("INSERT INTO batida VALUES (?, ?, ?, ?)", b.batidaId(), b.matricula(), b.data(), b.hora());
            Evento.publicar(tx, "BatidaRegistrada", b);
            return resposta(201, b);
        });
    }
}
