package br.com.caixaverse.infra;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Map;

public final class Http {
    private Http() {}

    public static Response resposta(int codigo, Object corpo) {
        return Response.status(codigo).type("application/json").entity(corpo).build();
    }

    public static void exigir(boolean condicao, int codigo, String motivo) {
        if (!condicao) throw new WebApplicationException(resposta(codigo, Map.of("erro", motivo)));
    }

    public static void validarChave(String matricula, String data) {
        exigir(matricula != null && matricula.matches("[A-Za-z0-9_-]{1,40}"), 400, "Matrícula inválida");
        exigir(data != null && data.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"), 400, "Use AAAA-MM-DD");
        try { LocalDate.parse(data); }
        catch (DateTimeParseException e) { exigir(false, 400, "Data inválida"); }
    }

    public static int minuto(String hora) {
        exigir(hora != null && hora.matches("([01][0-9]|2[0-3]):[0-5][0-9]"), 400, "Use HH:mm");
        return LocalTime.parse(hora).toSecondOfDay() / 60;
    }
}
