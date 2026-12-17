package br.com.caixaverse.apuracao;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EspelhoTest {
    private final List<Integer> dia = List.of(480, 720, 780, 1050);

    @Test void ordenaPorHoraEDescontaOIntervalo() {
        assertEquals(new Espelho("PRONTO", 1, 4, 480, 510, 30),
                Espelho.calcular(1, 480, List.of(1050, 720, 480, 780), null));
    }

    @Test void deficitTemSinalNegativo() {
        assertEquals(-30, Espelho.calcular(2, 540, dia, null).saldo());
    }

    @Test void semEscalaOuSemSaidaNaoHaSaldo() {
        var semEscala = Espelho.calcular(0, null, dia, null);
        assertEquals("PENDENTE", semEscala.status());
        assertNull(semEscala.saldo());
        var semSaida = Espelho.calcular(1, 480, dia.subList(0, 3), null);
        assertEquals("PENDENTE", semSaida.status());
        assertNull(semSaida.trabalhados());
    }

    @Test void colisaoDeHorarioRequerRevisao() {
        assertEquals("REVISAO", Espelho.calcular(1, 480, List.of(480, 720, 720, 1050), null).status());
    }

    @Test void batidaTardiaOuNovaEscalaAposFechamentoExigemRevisao() {
        assertEquals("FECHADO", Espelho.calcular(1, 480, dia, 1).status());
        assertEquals("REVISAO", Espelho.calcular(2, 450, dia, 1).status());
        assertEquals("REVISAO", Espelho.calcular(1, 480, List.of(480, 720, 780, 1050, 1100), 1).status());
    }
}
