package br.com.caixaverse.apuracao;

import java.util.List;

/** Regra fictícia para um dia com dois intervalos. Valores ausentes ficam nulos, nunca zero. */
public record Espelho(String status, int versaoEscala, int quantidadeBatidas,
                      Integer previstos, Integer trabalhados, Integer saldo) {
    public static Espelho calcular(int versao, Integer previstos, List<Integer> minutos, Integer versaoFechada) {
        int n = minutos.size();
        boolean repeticao = minutos.stream().distinct().count() != n;
        if (n > 4 || repeticao || (versaoFechada != null && versaoFechada != versao)) {
            return new Espelho("REVISAO", versao, n, previstos, null, null);
        }
        if (n != 4 || previstos == null) {
            return new Espelho("PENDENTE", versao, n, previstos, null, null);
        }

        var h = minutos.stream().sorted().toList();
        int trabalhados = h.get(1) - h.get(0) + h.get(3) - h.get(2);
        return new Espelho(versaoFechada == null ? "PRONTO" : "FECHADO",
                versao, n, previstos, trabalhados, trabalhados - previstos);
    }
}
