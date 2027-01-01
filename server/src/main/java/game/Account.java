package game;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/** Dados do jogador. Por enquanto ficam só na memória. */
public class Account {
    static final Map<String, Integer> PRICES = Map.of("Queijo", 3, "Cauda de rato", 8,
            "Adaga enferrujada", 50, "Pele de lobo", 15, "Presa de lobo", 25);
    static final int POTION_PRICE = 20;

    int id;
    int gold, potions = 3, sword = 1;
    final Map<String, Integer> depot = new LinkedHashMap<>();

    boolean vip, autoHunt;
    int repeatCount; // 0 = desligado, 5 ou 10 (10 só VIP)
    int potionPct;
    String training; // skill em treino offline: "sword", "shield" ou null
    long lastSeen; // 0 enquanto está conectado
    int level = 1, xp, swordSkill = 10, swordTries, shieldSkill = 10, shieldTries;

    int maxHp() {
        return 200 + 20 * (level - 1);
    }

    int xpNext() {
        return 100 * level;
    }

    /** Devolve true se subiu de level. */
    boolean addXp(int amount) {
        int before = level;
        xp += amount;
        while (xp >= xpNext()) {
            xp -= xpNext();
            level++;
        }
        return level > before;
    }

    int rollDamage(Random random) {
        return random.nextInt(10, 19) + 5 * (sword - 1) + 2 * (level - 1) + (swordSkill - 10);
    }

    int defense() {
        return (shieldSkill - 10) / 2;
    }

    void trainSword() {
        if (++swordTries >= (swordSkill - 9) * 15) {
            swordSkill++;
            swordTries = 0;
        }
    }

    void trainShield() {
        if (++shieldTries >= (shieldSkill - 9) * 15) {
            shieldSkill++;
            shieldTries = 0;
        }
    }

    static final long MAX_TRAIN_MINUTES = 240;
    static final int TRIES_PER_MINUTE = 3;

    /** Aplica o treino feito com o jogo fechado. Devolve o resumo, ou null. */
    String applyTraining(long now, double multiplier) {
        if (training == null || lastSeen == 0) return null;
        long minutes = Math.min((now - lastSeen) / 60_000, MAX_TRAIN_MINUTES);
        boolean sword = training.equals("sword");
        int before = sword ? swordSkill : shieldSkill;
        for (int i = (int) (minutes * TRIES_PER_MINUTE * multiplier); i > 0; i--) {
            if (sword) trainSword();
            else trainShield();
        }
        if (minutes == 0) return null;
        return "Treino offline (" + minutes + " min)\n" + (sword ? "Espada" : "Escudo")
                + ": skill " + before + " -> " + (sword ? swordSkill : shieldSkill);
    }

    /** Alterna: desligado, 5x, 10x (só VIP). */
    void nextRepeat() {
        repeatCount = repeatCount == 0 ? 5 : repeatCount == 5 && vip ? 10 : 0;
    }

    int swordPrice() {
        return 150 * sword;
    }

    void sellAll() {
        depot.forEach((item, amount) -> gold += PRICES.getOrDefault(item, 0) * amount);
        depot.clear();
    }

    void buy(String id) {
        if (id.equals("potion") && gold >= POTION_PRICE) {
            gold -= POTION_PRICE;
            potions++;
        } else if (id.equals("sword") && gold >= swordPrice()) {
            gold -= swordPrice();
            sword++;
        }
    }
}
