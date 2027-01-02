package game;

/** Atributos e magias de cada vocação. Ajuste o balanceamento aqui. */
enum Vocation {
    //      vida +lvl  mana +lvl alcance regen dano    magias (alvo único, alvo + 2, todos)
    KNIGHT(200, 25,    50,  5,     1,     1,   10, 18, new String[] {"Golpe forte", "Corte amplo", "Giro"},
            new int[] {15, 25, 40}, new double[] {2.2, 1.6, 1.3}),
    ARCHER(160, 15,   100, 10,     4,     2,    9, 16, new String[] {"Flecha forte", "Tiro triplo", "Chuva"},
            new int[] {20, 35, 55}, new double[] {2.2, 1.6, 1.3}),
    MAGE(120, 10,     200, 25,     4,     5,   12, 20, new String[] {"Centelha", "Bola de fogo", "Explosão"},
            new int[] {30, 55, 90}, new double[] {2.6, 2.0, 1.6});

    final int hp, hpPerLevel, mana, manaPerLevel, range, regen, minDamage, maxDamage;
    final String[] spells;
    final int[] costs;
    final double[] power;

    Vocation(int hp, int hpPerLevel, int mana, int manaPerLevel, int range, int regen, int minDamage,
             int maxDamage, String[] spells, int[] costs, double[] power) {
        this.hp = hp;
        this.hpPerLevel = hpPerLevel;
        this.mana = mana;
        this.manaPerLevel = manaPerLevel;
        this.range = range;
        this.regen = regen;
        this.minDamage = minDamage;
        this.maxDamage = maxDamage;
        this.spells = spells;
        this.costs = costs;
        this.power = power;
    }
}
