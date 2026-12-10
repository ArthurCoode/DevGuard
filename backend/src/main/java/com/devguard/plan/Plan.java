package com.devguard.plan;

/** Limites de cada plano. -1 = sem limite. Preço e cobrança ficam fora do código por enquanto. */
public enum Plan {
    FREE("Gratuito", 3, 5),
    PRO("Pro", 20, 25),
    BUSINESS("Business", -1, -1);

    private final String label;
    private final int maxProjects;
    private final int maxMembers;

    Plan(String label, int maxProjects, int maxMembers) {
        this.label = label;
        this.maxProjects = maxProjects;
        this.maxMembers = maxMembers;
    }

    public String label() {
        return label;
    }

    public int maxProjects() {
        return maxProjects;
    }

    public int maxMembers() {
        return maxMembers;
    }

    static boolean exceeds(int used, int limit) {
        return limit >= 0 && used >= limit;
    }

    /** Próximo plano que resolve o limite (para a mensagem de erro sugerir o upgrade certo). */
    public Plan next() {
        return this == FREE ? PRO : BUSINESS;
    }
}
