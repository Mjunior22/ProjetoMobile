package game;

import java.nio.charset.StandardCharsets;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccountStore {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AccountStore(JdbcTemplate db) {
        this.db = db;
    }

    /** Devolve null se deu certo, ou a mensagem de erro. */
    public String register(String user, String password) {
        if (!user.matches("[A-Za-z0-9_]{3,16}")) return "Usuário: 3 a 16 letras ou números";
        if (password.length() < 6 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            return "Senha: mínimo de 6 caracteres";
        try {
            db.update("INSERT INTO accounts (username, password_hash) VALUES (?, ?)",
                    user, encoder.encode(password));
            return null;
        } catch (DuplicateKeyException e) {
            return "Esse usuário já existe";
        }
    }

    /** Devolve null se usuário ou senha estiverem errados. */
    public Account login(String user, String password) {
        var found = db.query("SELECT * FROM accounts WHERE username = ?", (row, n) -> {
            if (!encoder.matches(password, row.getString("password_hash"))) return null;
            var a = new Account();
            a.id = row.getInt("id");
            a.gold = row.getInt("gold");
            a.potions = row.getInt("potions");
            a.sword = row.getInt("sword");
            a.level = row.getInt("level");
            a.vip = row.getBoolean("vip");
            var vocation = row.getString("vocation");
            a.vocation = vocation == null ? null : Vocation.valueOf(vocation);
            a.manaPotions = row.getInt("mana_potions");
            a.attackRunes = row.getInt("attack_runes");
            a.healRunes = row.getInt("heal_runes");
            a.runeType = row.getString("rune_type");
            a.distSkill = row.getInt("dist_skill");
            a.distTries = row.getInt("dist_tries");
            a.magicSkill = row.getInt("magic_skill");
            a.magicTries = row.getInt("magic_tries");
            a.autoHunt = row.getBoolean("auto_hunt");
            a.repeatCount = row.getInt("repeat_count");
            if (!a.vip && a.repeatCount > 5) a.repeatCount = 5; // VIP acabou
            a.potionPct = row.getInt("potion_pct");
            a.training = row.getString("training");
            a.lastSeen = row.getLong("last_seen");
            a.xp = row.getInt("xp");
            a.swordSkill = row.getInt("sword_skill");
            a.swordTries = row.getInt("sword_tries");
            a.shieldSkill = row.getInt("shield_skill");
            a.shieldTries = row.getInt("shield_tries");
            return a;
        }, user);
        if (found.isEmpty() || found.getFirst() == null) return null;
        var account = found.getFirst();
        db.query("SELECT item, amount FROM depot WHERE account_id = ?",
                row -> { account.depot.put(row.getString("item"), row.getInt("amount")); },
                account.id);
        return account;
    }

    @Transactional
    public void save(Account a) {
        db.update("UPDATE accounts SET gold = ?, potions = ?, sword = ?, level = ?, xp = ?, "
                + "sword_skill = ?, sword_tries = ?, shield_skill = ?, shield_tries = ?, "
                + "auto_hunt = ?, repeat_count = ?, potion_pct = ?, training = ?, last_seen = ?, "
                + "vocation = ?, mana_potions = ?, dist_skill = ?, dist_tries = ?, magic_skill = ?, magic_tries = ?, "
                + "attack_runes = ?, heal_runes = ?, rune_type = ? "
                + "WHERE id = ?",
                a.gold, a.potions, a.sword, a.level, a.xp,
                a.swordSkill, a.swordTries, a.shieldSkill, a.shieldTries,
                a.autoHunt, a.repeatCount, a.potionPct, a.training, a.lastSeen,
                a.vocation == null ? null : a.vocation.name(), a.manaPotions, a.distSkill, a.distTries,
                a.magicSkill, a.magicTries,
                a.attackRunes, a.healRunes, a.runeType, a.id);
        db.update("DELETE FROM depot WHERE account_id = ?", a.id);
        a.depot.forEach((item, amount) ->
                db.update("INSERT INTO depot (account_id, item, amount) VALUES (?, ?, ?)", a.id, item, amount));
    }
}
