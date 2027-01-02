package game;

import java.util.*;

/** Uma hunt em andamento: sala, wave, combate e loot. */
class Hunt {
    static final int WIDTH = 9, HEIGHT = 11, WAVES = 3, POTION_HEAL = 60;
    static final long ATTACK_MS = 2000, SPAWN_MS = 1500, POTION_MS = 1000;

    record Type(int minLevel, int hp, int maxDamage, int maxGold, int xp, String common, String uncommon) {}

    static final Map<String, Type> TYPES = Map.of(
            "rats", new Type(1, 40, 5, 10, 25, "Queijo", "Cauda de rato"),
            "wolves", new Type(3, 80, 10, 25, 60, "Pele de lobo", "Presa de lobo"));

    record Level(int min, int max) {} // monstros por onda

    static final Map<String, Level> LEVELS = Map.of(
            "easy", new Level(1, 3), "hard", new Level(3, 5), "hell", new Level(6, 8));

    static class Creature {
        int id, x, y, hp, maxHp;
        long lastAttack;

        Creature(int x, int y, int hp) {
            this.x = x;
            this.y = y;
            this.hp = maxHp = hp;
        }

        Map<String, Object> view() {
            return Map.of("id", id, "x", x, "y", y, "hp", hp, "max", maxHp);
        }
    }

    private final Random random = new Random();
    private final Account account;
    private final Type type;
    final String id;
    final Creature player;
    final List<Creature> monsters = new ArrayList<>();
    private final Map<String, Integer> items = new LinkedHashMap<>();
    private final Level level;
    int wave;
    private int gold;
    private long nextSpawn = System.currentTimeMillis() + SPAWN_MS, lastPotion;
    Map<String, Object> result; // preenchido quando a hunt termina
    long finishedAt;
    int mana;
    private long lastRegen, lastManaPotion, lastRune;
    private final long[] lastCast = new long[3];
    static final int[] UNLOCK_LEVEL = {1, 4, 8};
    static final long[] COOLDOWN = {4000, 6000, 10000};

    Hunt(String id, Account account) {
        this.id = id;
        this.type = typeOf(id);
        this.level = LEVELS.get(id.split(":")[1]);
        this.account = account;
        this.player = new Creature(WIDTH / 2, HEIGHT / 2, account.maxHp());
        this.mana = account.maxMana();
    }

    int left() {
        return monsters.size();
    }

    boolean drinkPotion() {
        long now = System.currentTimeMillis();
        if (result != null || account.potions == 0 || now - lastPotion < POTION_MS
                || player.hp == player.maxHp) return false;
        account.potions--;
        lastPotion = now;
        player.hp = Math.min(player.maxHp, player.hp + POTION_HEAL);
        return true;
    }

    /** Avança a simulação. Devolve true se algo mudou. */
    boolean tick(long now, List<Map<String, Object>> hits) {
        if (result != null) return false;
        boolean changed = false;
        if (monsters.isEmpty() && wave < WAVES) {
            if (nextSpawn == 0) nextSpawn = now + SPAWN_MS;
            if (now >= nextSpawn) {
                spawnWave(now);
                changed = true;
            }
        }

        if (player.hp * 100 < player.maxHp * account.potionPct && drinkPotion()) changed = true;

        if (now - lastRegen >= 1000 && mana < account.maxMana()) {
            mana = Math.min(account.maxMana(), mana + account.vocation.regen);
            lastRegen = now;
            changed = true;
        }
        if (mana * 100 < account.maxMana() * account.potionPct && drinkMana()) changed = true;
        if (account.autoHunt) {
            // No automático: runa de cura abaixo de 50%, runa de ataque com 3+ monstros, e magias
            boolean heal = account.runeType.equals("heal");
            if ((heal ? player.hp * 2 < player.maxHp : monsters.size() >= 3) && useRune(hits)) changed = true;
            for (int slot = monsters.size() >= 3 ? 2 : monsters.size() == 2 ? 1 : 0; slot >= 0; slot--) {
                if (cast(slot, hits)) {
                    changed = true;
                    break;
                }
            }
        }

        var target = monsters.stream().filter(this::inRange)
                .min(Comparator.comparingInt(this::distance)).orElse(null);
        if (target != null && now - player.lastAttack >= ATTACK_MS) {
            hits.add(hit(target, account.rollDamage(random)));
            account.trainMain();
            player.lastAttack = now;
            changed = true;
            if (target.hp == 0) {
                monsters.remove(target);
                reward();
            }
        }

        for (var m : monsters) {
            if (player.hp > 0 && now - m.lastAttack >= ATTACK_MS) {
                int damage = random.nextInt(1, type.maxDamage() + 1) - account.defense();
                hits.add(hit(player, Math.max(0, damage)));
                account.trainShield();
                m.lastAttack = now;
                changed = true;
            }
        }

        boolean won = wave == WAVES && monsters.isEmpty();
        if (player.hp == 0 || won) {
            finish(won);
            changed = true; // sempre avisa o app que a hunt acabou
        }
        return changed;
    }

    private void finish(boolean won) {
        finishedAt = System.currentTimeMillis();
        if (won) {
            account.gold += gold;
            items.forEach((item, n) -> account.depot.merge(item, n, Integer::sum));
        }
        result = Map.of("victory", won, "gold", won ? gold : 0,
                "items", won ? Map.copyOf(items) : Map.of());
    }

    private void reward() {
        if (account.addXp(type.xp())) {
            player.maxHp = player.hp = account.maxHp(); // subir de level cura
            mana = account.maxMana();
        }
        gold += random.nextInt(1, type.maxGold() + 1);
        if (random.nextInt(100) < 50) items.merge(type.common(), 1, Integer::sum);
        if (random.nextInt(100) < 25) items.merge(type.uncommon(), 1, Integer::sum);
        if (random.nextInt(100) < 5) items.merge("Adaga enferrujada", 1, Integer::sum);
    }

    private int distance(Creature m) {
        return Math.max(Math.abs(player.x - m.x), Math.abs(player.y - m.y));
    }

    private boolean inRange(Creature m) {
        return distance(m) <= account.vocation.range;
    }

    boolean drinkMana() {
        long now = System.currentTimeMillis();
        if (result != null || account.manaPotions == 0 || now - lastManaPotion < POTION_MS
                || mana == account.maxMana()) return false;
        account.manaPotions--;
        lastManaPotion = now;
        mana = Math.min(account.maxMana(), mana + 60);
        return true;
    }

    private Creature closest() {
        return monsters.stream().filter(this::inRange)
                .min(Comparator.comparingInt(this::distance)).orElse(null);
    }

    /** Magia 0: alvo único. 1: alvo e até 2 vizinhos. 2: todos ao redor do personagem. */
    boolean cast(int slot, List<Map<String, Object>> hits) {
        var v = account.vocation;
        long now = System.currentTimeMillis();
        if (result != null || account.level < UNLOCK_LEVEL[slot] || mana < v.costs[slot]
                || now - lastCast[slot] < COOLDOWN[slot]) return false;

        List<Creature> targets;
        if (slot == 2) {
            targets = monsters.stream().filter(this::adjacent).toList();
        } else {
            var first = closest();
            if (first == null) return false;
            targets = slot == 0 ? List.of(first) : monsters.stream()
                    .filter(m -> Math.abs(m.x - first.x) <= 1 && Math.abs(m.y - first.y) <= 1)
                    .sorted(Comparator.comparingInt(m -> m == first ? 0 : 1))
                    .limit(3).toList();
        }
        if (targets.isEmpty()) return false;

        for (var m : targets) {
            damage(m, (int) (account.rollDamage(random) * v.power[slot]), hits);
        }
        if (v == Vocation.MAGE) account.trainMain();
        mana -= v.costs[slot];
        lastCast[slot] = now;
        return true;
    }

    /** Usa a runa equipada (ataque ou cura). */
    boolean useRune(List<Map<String, Object>> hits) {
        long now = System.currentTimeMillis();
        if (result != null || now - lastRune < 2000) return false;
        if (account.runeType.equals("heal")) {
            if (account.healRunes == 0 || player.hp == player.maxHp) return false;
            account.healRunes--;
            player.hp = Math.min(player.maxHp, player.hp + 120 + 5 * account.level);
        } else {
            var target = closest();
            if (account.attackRunes == 0 || target == null) return false;
            account.attackRunes--;
            damage(target, 80 + 5 * account.level, hits);
        }
        lastRune = now;
        return true;
    }

    private void damage(Creature m, int amount, List<Map<String, Object>> hits) {
        hits.add(hit(m, amount));
        if (m.hp == 0) {
            monsters.remove(m);
            reward();
        }
    }

    private boolean adjacent(Creature m) {
        return Math.max(Math.abs(player.x - m.x), Math.abs(player.y - m.y)) == 1;
    }

    private Map<String, Object> hit(Creature c, int damage) {
        c.hp = Math.max(0, c.hp - damage);
        return Map.of("x", c.x, "y", c.y, "damage", damage);
    }

    /** Todos os monstros da onda surgem ao mesmo tempo, em volta do personagem. */
    private void spawnWave(long now) {
        var cells = new ArrayList<int[]>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) cells.add(new int[] {player.x + dx, player.y + dy});
            }
        }
        Collections.shuffle(cells, random);
        int amount = random.nextInt(level.min(), level.max() + 1);
        for (int i = 0; i < amount; i++) {
            var m = new Creature(cells.get(i)[0], cells.get(i)[1], type.hp());
            m.id = i + 1;
            m.lastAttack = now - ATTACK_MS + 1000; // primeiro golpe após 1 s
            monsters.add(m);
        }
        wave++;
        nextSpawn = 0;
    }

    /** Lê ids como "rats:easy". Devolve null se não existir. */
    static Type typeOf(String id) {
        var parts = id.split(":");
        return parts.length == 2 && LEVELS.containsKey(parts[1]) ? TYPES.get(parts[0]) : null;
    }
}
