package game;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Conexões e comandos. As regras de combate ficam em Hunt. */
public class GameHandler extends TextWebSocketHandler {
    static class Room {
        final WebSocketSession session;
        Account account; // null até o login
        Hunt hunt; // null na sala principal
        int run, runs; // hunt atual e total da série
        long lastMessage = System.currentTimeMillis();

        Room(WebSocketSession session) {
            this.session = session;
        }
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final double normalMultiplier, vipMultiplier;
    private final AccountStore store;

    public GameHandler(AccountStore store, double normalMultiplier, double vipMultiplier) {
        this.normalMultiplier = normalMultiplier;
        this.vipMultiplier = vipMultiplier;
        this.store = store;
        var loop = Executors.newSingleThreadScheduledExecutor(r -> {
            var thread = new Thread(r, "game-loop");
            thread.setDaemon(true);
            return thread;
        });
        loop.scheduleAtFixedRate(this::tickAll, 100, 100, TimeUnit.MILLISECONDS);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        rooms.put(session.getId(), new Room(session));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        String type, id, user, password;
        try {
            var json = mapper.readTree(message.getPayload());
            type = json.path("type").asString("");
            id = json.path("id").asString("");
            user = json.path("user").asString("");
            password = json.path("password").asString("");
        } catch (JacksonException e) {
            return;
        }
        var room = rooms.get(session.getId());
        if (room == null) return;

        synchronized (room) {
            room.lastMessage = System.currentTimeMillis();
            var account = room.account;
            if (account == null) {
                if (type.equals("register") || type.equals("login")) authenticate(room, type, user, password);
                return;
            }
            if (account.vocation == null) {
                if (!type.equals("vocation")) return;
                for (var v : Vocation.values()) {
                    if (v.name().equals(id)) account.vocation = v;
                }
                if (account.vocation == null) return;
                store.save(account);
                send(room, List.of());
                return;
            }
            var hunt = room.hunt;
            boolean atHome = hunt == null;
            switch (type) {
                case "hunt" -> {
                    var chosen = Hunt.typeOf(id);
                    boolean fighting = !atHome && hunt.result == null;
                    if (fighting || chosen == null || account.level < chosen.minLevel()) return;
                    room.hunt = new Hunt(id, account);
                    room.run = 1;
                    room.runs = Math.max(1, account.repeatCount);
                }
                case "home" -> {
                    room.hunt = null; // sair no meio perde o loot, mas não o XP
                    store.save(account);
                }
                case "config" -> {
                    if (id.equals("auto")) account.autoHunt = !account.autoHunt;
                    else if (id.equals("repeat")) account.nextRepeat();
                    else if (id.equals("rune_type")) account.runeType = account.runeType.equals("heal") ? "attack" : "heal";
                    else if (id.equals("potion"))
                        account.potionPct = account.potionPct == 0 ? 30 : account.potionPct >= 70 ? 0 : account.potionPct + 20;
                    store.save(account);
                }
                case "train" -> {
                    // Só vale na sala principal. Salva o treino e encerra a sessão.
                    if (!atHome || !(id.equals("main") || id.equals("shield"))) return;
                    account.training = id;
                    account.lastSeen = System.currentTimeMillis();
                    store.save(account);
                    room.account = null;
                    sendJson(room, Map.of("type", "bye"));
                    return;
                }
                case "sell", "buy" -> {
                    if (!atHome) return;
                    if (type.equals("sell")) account.sellAll();
                    else account.buy(id);
                    store.save(account);
                }
                case "potion" -> {
                    if (atHome || !hunt.drinkPotion()) return;
                    store.save(account);
                }
                case "mana" -> {
                    if (atHome || !hunt.drinkMana()) return;
                    store.save(account);
                }
                case "rune" -> {
                    var hits = new ArrayList<Map<String, Object>>();
                    if (atHome || !hunt.useRune(hits)) return;
                    store.save(account);
                    send(room, hits);
                    return;
                }
                case "spell" -> {
                    var hits = new ArrayList<Map<String, Object>>();
                    if (atHome || !hunt.cast(id.equals("2") ? 2 : id.equals("1") ? 1 : 0, hits)) return;
                    send(room, hits);
                    return;
                }
                default -> { return; }
            }
            send(room, List.of());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        var room = rooms.remove(session.getId());
        if (room != null) logout(room);
    }

    /** Salva e libera a conta. Pode ser chamado mais de uma vez. */
    private void logout(Room room) {
        synchronized (room) {
            var account = room.account;
            if (account == null) return;
            store.save(account);
            room.account = null;
            room.hunt = null;
        }
    }

    private synchronized void authenticate(Room room, String type, String user, String password) throws IOException {
        if (type.equals("register")) {
            var error = store.register(user, password);
            if (error != null) {
                sendJson(room, Map.of("type", "error", "text", error));
                return;
            }
        }
        var account = store.login(user, password);
        if (account == null) {
            sendJson(room, Map.of("type", "error", "text", "Usuário ou senha incorretos"));
            return;
        }
        // Se a conta estiver aberta em outra conexão, derruba a antiga
        for (var other : rooms.values()) {
            var current = other.account;
            if (other != room && current != null && current.id == account.id) {
                logout(other);
                sendJson(other, Map.of("type", "kicked"));
                other.session.close();
                account = store.login(user, password);
            }
        }
        var notice = account.applyTraining(System.currentTimeMillis(),
                account.vip ? vipMultiplier : normalMultiplier);
        account.training = null;
        account.lastSeen = 0;
        store.save(account);
        room.account = account;
        send(room, List.of());
        if (notice != null) sendJson(room, Map.of("type", "notice", "text", notice));
    }

    private void tickAll() {
        for (var room : rooms.values()) {
            try {
                synchronized (room) {
                    long now = System.currentTimeMillis();
                    if (now - room.lastMessage > 15_000) {
                        logout(room);
                        room.session.close();
                        continue;
                    }
                    var hunt = room.hunt;
                    if (hunt == null) continue;
                    if (hunt.result != null) {
                        if (room.run < room.runs && Boolean.TRUE.equals(hunt.result.get("victory"))
                                && now - hunt.finishedAt > 3000) {
                            room.hunt = new Hunt(hunt.id, room.account);
                            room.run++;
                            send(room, List.of());
                        }
                        continue;
                    }
                    var hits = new ArrayList<Map<String, Object>>();
                    boolean changed = hunt.tick(now, hits);
                    if (hunt.result != null) store.save(room.account);
                    if (changed) send(room, hits);
                }
            } catch (Exception e) {
                System.err.println("Erro na sala: " + e);
            }
        }
    }

    private void send(Room room, List<Map<String, Object>> hits) throws IOException {
        var a = room.account;
        var h = room.hunt;
        var state = new HashMap<String, Object>();
        state.put("type", "state");
        state.put("width", Hunt.WIDTH);
        state.put("height", Hunt.HEIGHT);
        state.put("screen", h == null ? "home" : "hunt");
        state.put("hunt", h == null ? null : h.id);
        state.put("gold", a.gold);
        state.put("potions", a.potions);
        state.put("sword", a.sword);
        state.put("swordPrice", a.swordPrice());
        state.put("depot", a.depot);
        state.put("level", a.level);
        state.put("xp", a.xp);
        state.put("xpNext", a.xpNext());
        state.put("swordSkill", a.swordSkill);
        state.put("shieldSkill", a.shieldSkill);
        state.put("player", h == null ? null : h.player.view());
        state.put("monsters", h == null ? List.of() : h.monsters.stream().map(Hunt.Creature::view).toList());
        state.put("left", h == null ? 0 : h.left());
        state.put("result", h == null ? null : h.result);
        state.put("hits", hits);
        state.put("unlocks", Hunt.UNLOCK_LEVEL);
        state.put("attackRunes", a.attackRunes);
        state.put("healRunes", a.healRunes);
        state.put("runeType", a.runeType);
        state.put("wave", h == null ? 0 : h.wave);
        state.put("waves", Hunt.WAVES);
        var v = a.vocation;
        state.put("vocation", v == null ? "" : v.name());
        state.put("spells", v == null ? List.of("", "", "") : List.of(v.spells));
        state.put("mana", h == null ? 0 : h.mana);
        state.put("maxMana", v == null ? 0 : a.maxMana());
        state.put("manaPotions", a.manaPotions);
        state.put("mainSkill", v == null ? 10 : a.mainSkill());
        state.put("vip", a.vip);
        state.put("autoHunt", a.autoHunt);
        state.put("repeatCount", a.repeatCount);
        state.put("run", room.run);
        state.put("runs", room.runs);
        state.put("potionPct", a.potionPct);
        sendJson(room, state);
    }

    private void sendJson(Room room, Object data) throws IOException {
        if (room.session.isOpen()) room.session.sendMessage(new TextMessage(mapper.writeValueAsString(data)));
    }
}
