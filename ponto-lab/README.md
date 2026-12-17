# Ponto Lab | CaixaVerse

**Como garantir o recibo de uma batida se a Folha estiver fora do ar?** Este laboratório executa quatro aplicações Java com Quarkus 3.33.5, HTTP e bancos H2 isolados. Um programa em Java reproduz o incidente e confere os resultados pelas APIs. Não é preciso instalar Docker, broker ou banco externo.

## Rodar em dois comandos

Use um JDK 17 ou superior e Maven 3.9.x. Confirme em `mvn -version` que o Maven usa um JDK compatível. Deixe livres as portas locais 8081 a 8084. Na pasta que contém este README e o POM principal, execute cada linha separadamente.

```sh
mvn package
java Demo.java
```

O primeiro build obtém dependências do Maven Central caso ainda não estejam em cache. O build executa oito testes e empacota os serviços. O segundo comando usa o modo de execução de código-fonte do JDK. Ele inicia Planejamento, Registro e Apuração, mantém a Folha desligada até observar uma falha de entrega e só então a inicia.

Ao final, procure esta mensagem.

```text
OK. Quatro batidas, um fechamento entregue e um saldo de +30 minutos.
```

Se alguma verificação falhar, o programa termina com erro. Na primeira linha, ele imprime a pasta temporária dos bancos e logs da rodada. As execuções usam pastas distintas. Ao terminar a demonstração, o programa encerra os processos iniciados por ele. O diretório temporário permanece disponível para diagnóstico.

## O caso de Ana

Ana tem matrícula A17 e escala v1 em 10/11/2026. O gestor prevê trabalho das 08h às 12h e das 13h às 17h. O terminal recebe a saída às 17h30. O intervalo não entra no cálculo.

| Observação | Resultado esperado |
|---|---|
| Mesmo ID b1, mesmo conteúdo, depois conteúdo diferente | HTTP 201, 200 e 409. Existe uma única entrada às 08h. |
| b3 chega antes de b2 e ainda falta b4 | Três marcações. Espelho PENDENTE e saldo nulo. Fechar retorna 409. |
| b4 chega às 17h30 | O espelho passa a PRONTO. São 240 + 270 = 510 minutos, contra 480 previstos. |
| RH pede v2, embora a escala seja v1 | A Apuração devolve 409. |
| O RH fecha v1 duas vezes durante a falha | HTTP 201 e 200. Um único fechamento fica pendente de entrega. |
| A Folha volta | A rotina de entrega obtém sucesso. A Folha registra 510 minutos e saldo de +30. |

## Testar passo a passo

Depois do build, em outra rodada, execute o comando abaixo.

```sh
java Demo.java servir
```

Nesse modo os quatro serviços iniciam juntos. Abra [roteiro.http](roteiro.http) no IntelliJ HTTP Client ou no VS Code com a extensão REST Client. Execute uma requisição por vez, da 01 à 17. Quando indicado, repita a consulta para dar tempo à entrega em segundo plano. Para interromper os serviços, use Ctrl+C no terminal do lançador.

Sem reiniciar, avance para [desafios.http](desafios.http), passos 18 a 23. Duas mensagens distintas tentam representar o mesmo fechamento. Examine a diferença entre aceitar uma identidade de evento nova e criar outro lançamento. Por fim, publique a escala v2 depois de fechar o dia. O estado vira `REVISAO`. A Folha conserva a primeira versão até que exista um processo explícito de retificação.

## Por onde ler o código

| Serviço | Porta | Decisão local | Entrada principal | Saída para o próximo contexto |
|---|---|---|---|---|
| [Planejamento](planejamento/src/main/java/br/com/caixaverse/planejamento/Planejamento.java) | 8081 | Valida horários e a próxima versão | `POST /escalas` | `EscalaPublicada` com carga prevista para a Apuração |
| [Registro](registro/src/main/java/br/com/caixaverse/registro/Registro.java) | 8082 | Aceita a batida e reconhece reenvios | `POST /batidas` | `BatidaRegistrada` para a Apuração |
| [Apuração](apuracao/src/main/java/br/com/caixaverse/apuracao/Apuracao.java) | 8083 | Projeta os fatos e valida o fechamento do RH | `GET /espelhos/A17/2026-11-10` e `POST /fechamentos` | `ApuracaoFechada` para a Folha |
| [Folha simulada](folha/src/main/java/br/com/caixaverse/folha/Folha.java) | 8084 | Valida totais e mantém um lançamento por matrícula e data | `POST /eventos` | `GET /lancamentos/A17/2026-11-10` |

O cálculo está em [Espelho.java](apuracao/src/main/java/br/com/caixaverse/apuracao/Espelho.java). Cada consumidor define os seus próprios tipos de leitura. O módulo técnico `infra` é uma biblioteca empacotada nas aplicações. Não existe um quinto processo.

1. [Banco.java](infra/src/main/java/br/com/caixaverse/infra/Banco.java) abre uma transação JDBC local. O exemplo serializa as operações de cada processo para tornar as disputas fáceis de observar.
2. [Evento.java](infra/src/main/java/br/com/caixaverse/infra/Evento.java) grava a mudança e a intenção de envio na mesma transação. Na recepção, a inbox preserva o ID e o conteúdo da mensagem junto com o efeito local.
3. [Relay.java](infra/src/main/java/br/com/caixaverse/infra/Relay.java) lê pendências, encerra a transação e chama `POST /eventos` no destino. A chamada HTTP aguarda a resposta do consumidor. Quem bate o ponto espera somente a gravação local.
4. Consulte `GET /outbox` nos emissores e `GET /saude` em cada aplicação. Em `/outbox`, `pendentes` é o total que ainda aguarda envio, `entregues` conta confirmações, `erros` conta itens retidos para análise e `falhas` acumula tentativas frustradas, inclusive as já recuperadas.

Falhas de conexão, timeout, 408, 429 e 5xx geram novas tentativas com intervalos de 0,5 a 8 segundos. Outros retornos sem sucesso param a entrega para análise. Uma queda após o consumo e antes de marcar o envio pode causar nova entrega. O consumidor reconhece o mesmo `eventId`. Uma chave de negócio adicional protege contra outro evento para o mesmo lançamento.

## Testes e diagnóstico

- `mvn test` executa os testes de escala, cálculo, revisão, rollback e consumo repetido. Após alterar código, rode `mvn package` antes de repetir a demonstração.
- Se faltar um JAR, confira se o build terminou com sucesso na raiz. O Quarkus usa a pasta inteira `target/quarkus-app` de cada serviço.
- Se uma porta estiver ocupada, encerre uma rodada anterior deste laboratório antes de começar outra. Se um serviço cair, abra o log com o nome dele na pasta indicada pelo lançador.
- Se duas leituras consecutivas divergirem, confira a versão da escala, a quantidade de batidas e a outbox da origem. O recibo da batida pode chegar antes da atualização do espelho.
- Para reproduzir o experimento de novo, inicie outra rodada. Evite usar dados pessoais ou de produção.

## Decisões didáticas

O caso considera uma matrícula por consulta, uma data local por jornada, quatro horários distintos, dois períodos de trabalho e um fechamento diário. O lançamento representa insumo para a folha. A simulação termina antes da remuneração, da consolidação mensal e de eventuais retificações. O turno que atravessa a meia-noite é uma extensão para a oficina.

O código foi desenhado para uso local, com uma instância por serviço. Não inclui autenticação, controle de acesso, observabilidade de produção nem coordenação entre réplicas. O consumidor compara o conteúdo serializado da reentrega e espera que o emissor preserve a mensagem. Para outros produtores, defina uma comparação semântica ou uma forma canônica. Para produção, discuta ainda fusos, corte da competência, reconciliação, limite de retentativas e proteção dos dados.

