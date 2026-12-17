import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Execute na raiz com "java Demo.java" ou "java Demo.java servir" depois de "mvn package".
 * O teste usa apenas HTTP. Ele não acessa as classes nem as tabelas dos serviços.
 */
public class Demo {
    static final Servico PLANEJAMENTO = new Servico("planejamento", 8081);
    static final Servico REGISTRO = new Servico("registro", 8082);
    static final Servico APURACAO = new Servico("apuracao", 8083);
    static final Servico FOLHA = new Servico("folha", 8084);
    static final Servico[] TODOS = {PLANEJAMENTO, REGISTRO, APURACAO, FOLHA};
    static final String ESPELHO = "/espelhos/A17/2026-11-10";
    static final String LANCAMENTO = "/lancamentos/A17/2026-11-10";
    static final Pattern POSITIVO = Pattern.compile("[1-9][0-9]*");
    static final HttpClient CLIENTE = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    static final Map<Servico, Process> filhos = new LinkedHashMap<>();
    static Path pasta;

    public static void main(String[] args) throws Exception {
        if (args.length > 1 || (args.length == 1 && !args[0].equals("servir"))) {
            throw new IllegalArgumentException("Use java Demo.java ou java Demo.java servir");
        }
        for (Servico s : TODOS) s.verificar();
        pasta = Files.createTempDirectory("caixaverse-ponto-").toAbsolutePath();
        System.out.println("Bancos e logs desta rodada em " + pasta);
        Runtime.getRuntime().addShutdownHook(new Thread(Demo::encerrar));
        try {
            iniciar(APURACAO);
            iniciar(PLANEJAMENTO);
            iniciar(REGISTRO);
            if (args.length == 0) {
                demonstrar();
            } else {
                iniciar(FOLHA);
                System.out.println("Abra roteiro.http. Use Ctrl+C para encerrar os quatro processos.");
                while (true) {
                    verificarFilhos();
                    Thread.sleep(1000);
                }
            }
        } finally {
            encerrar();
        }
    }

    static void demonstrar() throws Exception {
        System.out.println("\n1. Publicar a escala de Ana. A Folha permanece desligada.");
        PLANEJAMENTO.post("/escalas", """
                {"matricula":"A17","data":"2026-11-10","versao":1,
                 "horarios":["08:00","12:00","13:00","17:00"]}
                """, 201);

        System.out.println("\n2. Repetir a primeira batida e tentar reaproveitar seu ID com outra hora.");
        batida("b1", "08:00", 201);
        batida("b1", "08:00", 200);
        batida("b1", "08:01", 409);

        System.out.println("\n3. Receber b3 antes de b2. A saída do expediente ainda falta.");
        batida("b3", "13:00", 201);
        batida("b2", "12:00", 201);
        APURACAO.aguardar(ESPELHO, Map.of("status", "PENDENTE", "versaoEscala", 1, "quantidadeBatidas", 3));
        fechar(1, 409);

        System.out.println("\n4. Completar os dois intervalos e conferir o saldo de +30 minutos.");
        batida("b4", "17:30", 201);
        APURACAO.aguardar(ESPELHO, Map.of("status", "PRONTO", "versaoEscala", 1,
                "quantidadeBatidas", 4, "previstos", 480, "trabalhados", 510, "saldo", 30));
        REGISTRO.aguardar("/outbox", Map.of("pendentes", 0, "entregues", 4));

        System.out.println("\n5. Recusar a versão errada, fechar com v1 e repetir o fechamento.");
        fechar(2, 409);
        fechar(1, 201);
        fechar(1, 200);
        APURACAO.aguardar(ESPELHO, Map.of("status", "FECHADO", "saldo", 30));
        APURACAO.aguardar("/outbox", Map.of("pendentes", 1, "entregues", 0, "falhas", POSITIVO, "erros", 0));

        System.out.println("\n6. Iniciar a Folha. O relay deve entregar o fechamento sem novo comando.");
        iniciar(FOLHA);
        FOLHA.aguardar(LANCAMENTO, Map.of("previstos", 480, "trabalhados", 510, "saldo", 30));
        APURACAO.aguardar("/outbox", Map.of("pendentes", 0, "entregues", 1, "erros", 0));
        System.out.println("\nOK. Quatro batidas, um fechamento entregue e um saldo de +30 minutos.");
    }

    static void batida(String id, String hora, int esperado) throws Exception {
        REGISTRO.post("/batidas", """
                {"batidaId":"%s","matricula":"A17","data":"2026-11-10","hora":"%s"}
                """.formatted(id, hora), esperado);
    }

    static void fechar(int versao, int esperado) throws Exception {
        APURACAO.post("/fechamentos", """
                {"matricula":"A17","data":"2026-11-10","versaoEscala":%d,"batidasEsperadas":4}
                """.formatted(versao), esperado);
    }

    record Servico(String nome, int porta) {
        String jar() { return nome + "/target/quarkus-app/quarkus-run.jar"; }
        URI uri(String caminho) { return URI.create("http://127.0.0.1:" + porta + caminho); }

        void verificar() throws IOException {
            if (!Files.isRegularFile(Path.of(jar()))) {
                throw new IOException("Falta " + jar() + ". Execute mvn package na raiz do projeto.");
            }
            try (ServerSocket teste = new ServerSocket()) {
                teste.setReuseAddress(false);
                teste.bind(new InetSocketAddress("127.0.0.1", porta));
            } catch (IOException e) {
                throw new IOException("Porta " + porta + " indisponível para " + nome + ".", e);
            }
        }

        void post(String caminho, String json, int esperado) throws Exception {
            var pedido = HttpRequest.newBuilder(uri(caminho)).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            var resposta = CLIENTE.send(pedido, HttpResponse.BodyHandlers.ofString());
            System.out.printf("POST %s%s   HTTP %d   %s%n", nome, caminho, resposta.statusCode(), resposta.body());
            if (resposta.statusCode() != esperado) {
                throw new AssertionError("Esperava HTTP " + esperado + " para " + uri(caminho));
            }
        }

        // Consultar até que a projeção convirja. Cada espera tem prazo e diagnóstico.
        void aguardar(String caminho, Map<String, Object> esperado) throws Exception {
            long limite = System.nanoTime() + Duration.ofSeconds(60).toNanos();
            String ultimo = "";
            var pedido = HttpRequest.newBuilder(uri(caminho)).timeout(Duration.ofSeconds(3)).GET().build();
            do {
                verificarFilhos();
                try {
                    var resposta = CLIENTE.send(pedido, HttpResponse.BodyHandlers.ofString());
                    ultimo = "HTTP " + resposta.statusCode() + " " + resposta.body();
                    if (resposta.statusCode() == 200 && confere(resposta.body(), esperado)) {
                        System.out.printf("GET  %s%s   %s%n", nome, caminho, ultimo);
                        return;
                    }
                } catch (IOException e) {
                    ultimo = e.toString();
                }
                Thread.sleep(200);
            } while (System.nanoTime() < limite);
            throw new AssertionError(uri(caminho) + " não convergiu para " + esperado
                    + ". Última resposta: " + ultimo + ". Veja os logs em " + pasta);
        }
    }

    // Apenas os campos escalares conhecidos do laboratório, sem depender de uma biblioteca JSON.
    static boolean confere(String json, Map<String, Object> esperado) {
        for (var campo : esperado.entrySet()) {
            Object valor = campo.getValue();
            String literal = valor instanceof String ? "\"" + valor + "\"" : valor.toString();
            String padrao = valor instanceof Pattern p ? p.pattern() : Pattern.quote(literal);
            String expressao = "\"" + campo.getKey() + "\"\\s*:\\s*" + padrao + "\\s*[,}]";
            if (!Pattern.compile(expressao).matcher(json).find()) return false;
        }
        return true;
    }

    static void iniciar(Servico s) throws Exception {
        Path dados = Files.createDirectories(pasta.resolve(s.nome));
        String java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        var comando = new ProcessBuilder(java, "-Xmx192m", "-Dquarkus.http.host=127.0.0.1",
                "-Dlab.dir=" + dados.toString().replace('\\', '/'), "-jar", s.jar())
                .redirectErrorStream(true).redirectOutput(pasta.resolve(s.nome + ".log").toFile());
        synchronized (Demo.class) {
            filhos.put(s, comando.start());
        }
        s.aguardar("/saude", Map.of());
    }

    static synchronized void verificarFilhos() {
        filhos.forEach((s, p) -> {
            if (!p.isAlive()) {
                throw new IllegalStateException(s.nome + " terminou com código " + p.exitValue()
                        + ". Consulte " + pasta.resolve(s.nome + ".log"));
            }
        });
    }

    static synchronized void encerrar() {
        // Somente processos criados por esta execução. Nunca encerrar um PID pela porta.
        filhos.values().forEach(Process::destroy);
        for (Process p : filhos.values()) {
            try {
                if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
            } catch (InterruptedException e) {
                p.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
        filhos.clear();
    }
}
