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

    Vocation vocation; // null até escolher
    int attackRunes = 2, healRunes = 2;
    String runeType = "attack";
    int manaPotions = 3, distSkill = 10, distTries, magicSkill = 10, magicTries;

    int maxHp() {
        return vocation.hp + vocation.hpPerLevel * (level - 1);
    }

    int maxMana() {
        return vocation.mana + vocation.manaPerLevel * (level - 1);
    }

    /** Skill principal da vocação. */
    int mainSkill() {
        if (vocation == Vocation.ARCHER) return distSkill;
        return vocation == Vocation.MAGE ? magicSkill : swordSkill;
    }

    void trainMain() {
        if (vocation == Vocation.ARCHER) {
            if (++distTries >= (distSkill - 9) * 15) { distSkill++; distTries = 0; }
        } else if (vocation == Vocation.MAGE) {
            if (++magicTries >= (magicSkill - 9) * 15) { magicSkill++; magicTries = 0; }
        } else {
            trainSword();
        }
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
        return random.nextInt(vocation.minDamage, vocation.maxDamage + 1)
                + 5 * (sword - 1) + 2 * (level - 1) + (mainSkill() - 10);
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
        boolean main = !training.equals("shield");
        if (vocation == null) return null;
        int before = main ? mainSkill() : shieldSkill;
        for (int i = (int) (minutes * TRIES_PER_MINUTE * multiplier); i > 0; i--) {
            if (main) trainMain();
            else trainShield();
        }
        if (minutes == 0) return null;
        return "Treino offline (" + minutes + " min)\n" + (!main ? "Escudo" : vocation == Vocation.ARCHER ? "Distância"
                : vocation == Vocation.MAGE ? "Magia" : "Espada")
                + ": skill " + before + " -> " + (main ? mainSkill() : shieldSkill);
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
        if (id.equals("rune_attack") && gold >= 30) {
            gold -= 30;
            attackRunes++;
        } else if (id.equals("rune_heal") && gold >= 30) {
            gold -= 30;
            healRunes++;
        } else if (id.equals("mana") && gold >= 25) {
            gold -= 25;
            manaPotions++;
        } else if (id.equals("potion") && gold >= POTION_PRICE) {
            gold -= POTION_PRICE;
            potions++;
        } else if (id.equals("sword") && gold >= swordPrice()) {
            gold -= swordPrice();
            sword++;
        }
    }
}
