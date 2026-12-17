package br.com.caixaverse.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class EventoTest {
    final Banco banco = new Banco();

    @BeforeEach void iniciar() {
        var fonte = new JdbcDataSource();
        fonte.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        banco.fonte = fonte;
        banco.criar("CREATE TABLE fato (id INT)",
                "CREATE TABLE outbox (event_id VARCHAR PRIMARY KEY, corpo CLOB)",
                "CREATE TABLE inbox (event_id VARCHAR PRIMARY KEY, corpo CLOB)");
    }

    @Test void rollbackNaoPublicaEventoFantasma() {
        assertThrows(IllegalStateException.class, () -> banco.tx(tx -> {
            tx.executar("INSERT INTO fato VALUES (1)");
            Evento.publicar(tx, "FatoCriado", Map.of("id", 1));
            throw new IllegalStateException("Queda antes do commit");
        }));
        assertEquals(0, contar("fato"));
        assertEquals(0, contar("outbox"));
    }

    @Test void consumidorReverteFalhaERetentativaGeraUmUnicoEfeito() {
        var evento = new Evento("e-1", "FatoCriado", 1, new ObjectMapper().valueToTree(Map.of("id", 1)));
        assertThrows(IllegalStateException.class, () -> banco.tx(tx -> {
            evento.consumir(tx, () -> tx.executar("INSERT INTO fato VALUES (1)"));
            throw new IllegalStateException("Falha no consumidor");
        }));
        assertEquals(0, contar("inbox"));
        assertEquals(0, contar("fato"));

        for (int i = 0; i < 2; i++) {
            boolean novo = banco.tx(tx -> evento.consumir(tx, () -> tx.executar("INSERT INTO fato VALUES (1)")));
            assertEquals(i == 0, novo);
        }
        assertEquals(1, contar("inbox"));
        assertEquals(1, contar("fato"));
    }

    private int contar(String tabela) {
        return banco.tx(tx -> tx.primeiro("SELECT COUNT(*) FROM " + tabela, r -> r.getInt(1)).orElseThrow());
    }
}
