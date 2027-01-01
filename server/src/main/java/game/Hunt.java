package game;

import java.util.*;

/** Uma hunt em andamento: sala, wave, combate e loot. */
class Hunt {
    static final int WIDTH = 9, HEIGHT = 11, WAVE_SIZE = 6, POTION_HEAL = 60;
    static final long STEP_MS = 200, MONSTER_STEP_MS = 600, ATTACK_MS = 2000, SPAWN_MS = 2500, POTION_MS = 1000;

    record Type(int minLevel, int hp, int maxDamage, int maxGold, int xp, String common, String uncommon) {}

    static final Map<String, Type> TYPES = Map.of(
            "rats", new Type(1, 40, 5, 10, 25, "Queijo", "Cauda de rato"),
            "wolves", new Type(3, 80, 10, 25, 60, "Pele de lobo", "Presa de lobo"));

    static class Creature {
        int id, x, y, hp, maxHp;
        long lastMove, lastAttack;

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
    private int spawned, gold;
    private long nextSpawn = System.currentTimeMillis() + SPAWN_MS, lastPotion;
    Map<String, Object> result; // preenchido quando a hunt termina
    long finishedAt;

    Hunt(String id, Account account) {
        this.id = id;
        this.type = TYPES.get(id);
        this.account = account;
        this.player = new Creature(WIDTH / 2, HEIGHT / 2, account.maxHp());
    }

    int left() {
        return WAVE_SIZE - spawned + monsters.size();
    }

    boolean move(String dir) {
        long now = System.currentTimeMillis();
        if (result != null || now - player.lastMove < STEP_MS) return false;
        int x = player.x, y = player.y;
        switch (dir) {
            case "up" -> y--;
            case "down" -> y++;
            case "left" -> x--;
            case "right" -> x++;
            default -> { return false; }
        }
        if (x < 0 || y < 0 || x >= WIDTH || y >= HEIGHT || occupied(x, y)) return false;
        player.x = x;
        player.y = y;
        player.lastMove = now;
        return true;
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
        if (spawned < WAVE_SIZE && now >= nextSpawn) {
            spawn(now);
            changed = true;
        }

        if (account.autoHunt && autoStep()) changed = true;
        if (player.hp * 100 < player.maxHp * account.potionPct && drinkPotion()) changed = true;

        var target = monsters.stream().filter(this::adjacent).findFirst().orElse(null);
        if (target != null && now - player.lastAttack >= ATTACK_MS) {
            hits.add(hit(target, account.rollDamage(random)));
            account.trainSword();
            player.lastAttack = now;
            changed = true;
            if (target.hp == 0) {
                monsters.remove(target);
                reward();
            }
        }

        for (var m : monsters) {
            if (adjacent(m)) {
                if (player.hp > 0 && now - m.lastAttack >= ATTACK_MS) {
                    int damage = random.nextInt(1, type.maxDamage() + 1) - account.defense();
                    hits.add(hit(player, Math.max(0, damage)));
                    account.trainShield();
                    m.lastAttack = now;
                    changed = true;
                }
            } else if (now - m.lastMove >= MONSTER_STEP_MS) {
                chase(m);
                m.lastMove = now;
                changed = true;
            }
        }

        boolean won = spawned == WAVE_SIZE && monsters.isEmpty();
        if (player.hp == 0 || won) finish(won);
        return changed;
    }

    /** Anda em direção ao monstro mais próximo. */
    private boolean autoStep() {
        if (monsters.stream().anyMatch(this::adjacent)) return false;
        var target = monsters.stream().min(Comparator.comparingInt(
                (Creature m) -> Math.abs(m.x - player.x) + Math.abs(m.y - player.y))).orElse(null);
        if (target == null) return false;
        int dx = target.x - player.x, dy = target.y - player.y;
        String horizontal = dx > 0 ? "right" : dx < 0 ? "left" : "";
        String vertical = dy > 0 ? "down" : dy < 0 ? "up" : "";
        boolean first = Math.abs(dx) > Math.abs(dy);
        return move(first ? horizontal : vertical) || move(first ? vertical : horizontal);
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
        }
        gold += random.nextInt(1, type.maxGold() + 1);
        if (random.nextInt(100) < 50) items.merge(type.common(), 1, Integer::sum);
        if (random.nextInt(100) < 25) items.merge(type.uncommon(), 1, Integer::sum);
        if (random.nextInt(100) < 5) items.merge("Adaga enferrujada", 1, Integer::sum);
    }

    private boolean adjacent(Creature m) {
        return Math.max(Math.abs(player.x - m.x), Math.abs(player.y - m.y)) == 1;
    }

    private boolean occupied(int x, int y) {
        return (player.x == x && player.y == y) || monsters.stream().anyMatch(m -> m.x == x && m.y == y);
    }

    private Map<String, Object> hit(Creature c, int damage) {
        c.hp = Math.max(0, c.hp - damage);
        return Map.of("x", c.x, "y", c.y, "damage", damage);
    }

    private void chase(Creature m) {
        int dx = player.x - m.x, dy = player.y - m.y;
        boolean horizontalFirst = Math.abs(dx) > Math.abs(dy);
        for (boolean horizontal : new boolean[] {horizontalFirst, !horizontalFirst}) {
            int x = m.x + (horizontal ? Integer.signum(dx) : 0);
            int y = m.y + (horizontal ? 0 : Integer.signum(dy));
            if (!occupied(x, y)) {
                m.x = x;
                m.y = y;
                return;
            }
        }
    }

    private void spawn(long now) {
        int x, y;
        do {
            x = random.nextInt(WIDTH);
            y = random.nextInt(HEIGHT);
        } while (occupied(x, y) || Math.max(Math.abs(player.x - x), Math.abs(player.y - y)) < 3);
        var m = new Creature(x, y, type.hp());
        m.id = ++spawned;
        m.lastMove = now;
        monsters.add(m);
        nextSpawn = now + SPAWN_MS;
    }
}
