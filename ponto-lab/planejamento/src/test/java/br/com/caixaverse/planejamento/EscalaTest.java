package br.com.caixaverse.planejamento;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class EscalaTest {
    @Test void somaDoisPeriodosPlanejados() {
        var escala = new Planejamento.Escala("A17", "2026-11-10", 1,
                List.of("08:00", "12:00", "13:00", "17:00"));
        assertEquals(480, escala.previstos());
    }
}
