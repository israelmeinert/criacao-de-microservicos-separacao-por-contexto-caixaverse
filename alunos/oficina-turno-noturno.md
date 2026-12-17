# O turno que atravessou a meia-noite

**Oficina de arquitetura do CaixaVerse para grupos de 4 a 6 pessoas**  
25 minutos de desenho e 10 minutos de discussão. A entrega é um único desenho no Excalidraw. A atividade dispensa código.

## O problema da unidade Norte

Um monólito mantém a escala, recebe batidas, calcula as horas e envia o resultado à Folha. Uma única rotina tenta salvar a saída, recalcular o turno e chamar a Folha antes de responder ao terminal. Quando a resposta demora, o terminal reenvia a mesma batida. O relatório atual agrupa as marcações pela data do calendário.

A unidade Norte começou a operar à noite. A equipe precisa manter o registro de ponto disponível quando a Folha falha e explicar ao RH como chegou a cada saldo, inclusive depois de uma correção.

## O caso de Bruno

Bruno tem matrícula `B42`. O turno `N-42` começa às 22h de **10/11/2026** e termina às 06h de **11/11/2026**, com intervalo das 02h às 03h. A escala na versão 1 prevê **420 minutos** de trabalho. Todos os horários usam o mesmo fuso, UTC−03.

| Data e hora | O que ocorreu |
| --- | --- |
| 10/11, 22h | O sistema recebeu a entrada. |
| 11/11, 02h e 03h | O sistema recebeu a saída para o intervalo e a volta. |
| 11/11, 06h15 | O terminal T7 estava sem rede e guardou a saída de ID `b4`. |
| 11/11, 07h | O RH tentou fechar o turno com os dados disponíveis no servidor. |
| 11/11, 08h10 | O terminal enviou `b4`. A confirmação se perdeu no caminho de volta. |
| 11/11, 08h11 | O terminal reenviou `b4` com o mesmo conteúdo. |
| 11/11, 08h20 | A Folha ficou indisponível. |
| 11/11, 08h30 | O RH solicitou o fechamento novamente. |
| 11/11, 09h | A Folha voltou a responder. |
| 11/11, 09h20 | A gestora aprovou a correção da saída para 06h05 por erro de marcação. |

Para esta atividade, a **data de referência** é a do início do turno. O RH exige os dois pares completos para fechar. A equipe deve conseguir fechar mesmo durante a indisponibilidade da Folha. A Folha aceita retificações e precisa refletir apenas o resultado vigente. Toda correção deve preservar a marcação original, o motivo e a autoria.

Calcule os minutos decorridos nos dois períodos trabalhados e subtraia os 420 minutos previstos para obter o saldo. Considere apenas essa regra fictícia. Adicionais, tolerâncias, valores monetários e regras trabalhistas ficam fora do exercício.

## O que desenhar em 25 minutos

Abra `turno-noturno.excalidraw` no Excalidraw e salve uma cópia com o nome do grupo. Escolham quem vai desenhar e quem vai defender as decisões.

1. **Delimitem os contextos em 8 minutos.** Dentro de cada fronteira, escrevam uma decisão de negócio, os dados que só aquele contexto altera e uma regra que precisa garantir. Indiquem quais módulos continuariam juntos no monólito e quais virariam serviços. Justifiquem pelo menos uma separação e uma permanência.
2. **Desenhem o caminho de uma saída em 12 minutos.** Comecem no terminal e terminem na Folha. Em cada seta, indiquem a origem, o destino, o nome do comando, consulta ou evento e se o remetente espera a resposta. Detalhem um contrato de entrada e um de integração, com campos de exemplo. Registrem o que o RH vê às 07h, às 08h30 e depois da correção. Mostrem os totais em minutos e como o desenho trata reenvio, atraso, indisponibilidade e retificação.
3. **Planejem a primeira mudança em 5 minutos.** Escolham uma parte para migrar, definam quem escreve durante a transição e como comparar os resultados. Escrevam uma condição mensurável para interromper ou reverter a mudança e uma ação que preserve os dados já aceitos.

## Defesa da proposta

Dois grupos terão **3 minutos cada**. Sigam o caminho de `b4` no desenho e expliquem uma decisão que custaria caro desfazer. Nos **4 minutos restantes**, a turma compara os desenhos.

**Pergunta para o debate**  
Se a Folha receber a primeira versão do fechamento depois da correção, que regra impede a volta do saldo antigo?

## Como a turma será avaliada

| Critério | Pontos |
| --- | ---: |
| Fronteiras coerentes e um responsável por cada dado | 2 |
| Cálculo do turno e condições de fechamento | 2 |
| Contratos e escolha entre comunicação síncrona e assíncrona | 2 |
| Recuperação de falhas e retificação sem efeitos duplicados | 2 |
| Migração incremental e reversão verificável | 2 |
| **Total** | **10** |
