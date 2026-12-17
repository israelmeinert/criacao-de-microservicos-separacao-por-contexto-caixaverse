package br.com.caixaverse.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.util.UUID;
import static br.com.caixaverse.infra.Http.exigir;

/** Só o envelope é reaproveitado. Cada consumidor define o contrato de leitura de dados. */
public record Evento(String eventId, String tipo, int schemaVersion, JsonNode dados) {
    private static final ObjectMapper JSON = new ObjectMapper()
            .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public static String publicar(Banco.Tx tx, String tipo, Object dados) throws SQLException {
        String id = UUID.randomUUID().toString();
        var evento = new Evento(id, tipo, 1, JSON.valueToTree(dados));
        tx.executar("INSERT INTO outbox (event_id, corpo) VALUES (?, ?)", id, JSON.valueToTree(evento).toString());
        return id;
    }

    @FunctionalInterface public interface Acao { void aplicar() throws SQLException; }

    public boolean consumir(Banco.Tx tx, Acao acao) throws SQLException {
        exigir(eventId != null && !eventId.isBlank() && eventId.length() <= 100
                && tipo != null && schemaVersion == 1 && dados != null && dados.isObject(),
                400, "Envelope ou schemaVersion inválido");
        var anterior = tx.primeiro("SELECT corpo FROM inbox WHERE event_id=?", r -> r.getString(1), eventId);
        String corpo = JSON.valueToTree(this).toString();
        if (anterior.isPresent()) {
            exigir(anterior.get().equals(corpo), 409, "Mesmo eventId com outro conteúdo");
            return false;
        }
        // O efeito e o recibo ficam na mesma transação. Uma falha reverte os dois.
        acao.aplicar();
        tx.executar("INSERT INTO inbox VALUES (?, ?)", eventId, corpo);
        return true;
    }

    public <T> T ler(Class<T> contrato) {
        try { return JSON.convertValue(dados, contrato); }
        catch (IllegalArgumentException e) {
            throw new jakarta.ws.rs.BadRequestException("Dados incompatíveis com " + tipo, e);
        }
    }
}
