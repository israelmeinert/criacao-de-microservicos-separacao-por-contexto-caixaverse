package br.com.caixaverse.infra;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Uma instância de serviço, um H2 privado e uma transação local por operação. */
@ApplicationScoped
public class Banco {
    @Inject DataSource fonte;

    @FunctionalInterface public interface Trabalho<T> { T aplicar(Tx tx) throws SQLException; }
    @FunctionalInterface public interface Leitor<T> { T ler(ResultSet linha) throws SQLException; }

    // Serialização local torna a disputa entre dois comandos determinística no laboratório.
    // O relay solta este lock ANTES do HTTP. Múltiplas réplicas exigiriam locks no banco.
    public synchronized <T> T tx(Trabalho<T> trabalho) {
        try (Connection c = fonte.getConnection()) {
            c.setAutoCommit(false);
            try {
                T resultado = trabalho.aplicar(new Tx(c));
                c.commit();
                return resultado;
            } catch (RuntimeException | SQLException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Falha na transação local", e);
        }
    }

    public void criar(String... comandos) {
        tx(tx -> {
            for (String comando : comandos) tx.executar(comando);
            return null;
        });
    }

    public record Tx(Connection conexao) {
        private PreparedStatement preparar(String sql, Object... valores) throws SQLException {
            var stmt = conexao.prepareStatement(sql);
            for (int i = 0; i < valores.length; i++) stmt.setObject(i + 1, valores[i]);
            return stmt;
        }
        public void executar(String sql, Object... valores) throws SQLException {
            try (var stmt = preparar(sql, valores)) { stmt.executeUpdate(); }
        }
        public <T> List<T> listar(String sql, Leitor<T> leitor, Object... valores) throws SQLException {
            try (var stmt = preparar(sql, valores); var rs = stmt.executeQuery()) {
                List<T> itens = new ArrayList<>();
                while (rs.next()) itens.add(leitor.ler(rs));
                return itens;
            }
        }
        public <T> Optional<T> primeiro(String sql, Leitor<T> leitor, Object... valores) throws SQLException {
            return listar(sql, leitor, valores).stream().findFirst();
        }
    }
}
