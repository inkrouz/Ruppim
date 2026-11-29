package su.ruppim.combo;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.player.PlayerAnimationEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerToggleSprintEvent;
import cn.nukkit.math.Vector3;
import cn.nukkit.network.protocol.AnimatePacket;
import cn.nukkit.utils.Config;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PvP combo system: the strength of a hit is decided half by the click speed (CPS)
 * and half by skill (aim, timing, sprint reset, critical hits).
 */
public class ComboListener implements Listener {

    private static final class State {
        final Deque<Long> clicks = new ArrayDeque<>();
        long lastSprintToggle;
        UUID comboTarget;
        int combo;
        long lastComboHit;
        final Map<UUID, Long> lastHitOn = new HashMap<>();
    }

    private final Map<UUID, State> states = new HashMap<>();
    private final Set<UUID> hudOff = new HashSet<>();

    private final double wCps;
    private final double wSkill;
    private final double cpsCap;
    private final double maxHuman;
    private final double sAim;
    private final double sTiming;
    private final double sSprint;
    private final double sCrit;
    private final double aimMaxAngle;
    private final double kbMin;
    private final double kbMax;
    private final double dmgMin;
    private final double dmgMax;
    private final boolean playersOnly;
    private final long comboTimeout;

    public ComboListener(Config c) {
        double a = Math.max(0, c.getDouble("weights.cps", 0.5));
        double b = Math.max(0, c.getDouble("weights.skill", 0.5));
        double sum = a + b <= 0 ? 1 : a + b;
        this.wCps = a / sum;
        this.wSkill = b / sum;
        this.cpsCap = Math.max(1, c.getDouble("cps.cap", 12));
        this.maxHuman = Math.max(this.cpsCap, c.getDouble("cps.max-human", 20));
        double x = c.getDouble("skill.aim", 0.40);
        double y = c.getDouble("skill.timing", 0.30);
        double z = c.getDouble("skill.sprint-reset", 0.15);
        double w = c.getDouble("skill.critical", 0.15);
        double total = x + y + z + w <= 0 ? 1 : x + y + z + w;
        this.sAim = x / total;
        this.sTiming = y / total;
        this.sSprint = z / total;
        this.sCrit = w / total;
        this.aimMaxAngle = Math.max(1, c.getDouble("skill.aim-max-angle", 25));
        this.kbMin = c.getDouble("effect.knockback-min", 0.75);
        this.kbMax = c.getDouble("effect.knockback-max", 1.25);
        this.dmgMin = c.getDouble("effect.damage-min", 0.92);
        this.dmgMax = c.getDouble("effect.damage-max", 1.08);
        this.playersOnly = c.getBoolean("players-only", true);
        this.comboTimeout = c.getLong("combo-timeout-ms", 1500);
    }

    public boolean toggleHud(Player player) {
        if (!this.hudOff.remove(player.getUniqueId())) {
            this.hudOff.add(player.getUniqueId());
            return false;
        }
        return true;
    }

    private State state(Player player) {
        return this.states.computeIfAbsent(player.getUniqueId(), k -> new State());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        this.states.remove(event.getPlayer().getUniqueId());
        this.hudOff.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != AnimatePacket.Action.SWING_ARM) {
            return;
        }
        State state = this.state(event.getPlayer());
        long now = System.currentTimeMillis();
        state.clicks.addLast(now);
        while (!state.clicks.isEmpty() && now - state.clicks.peekFirst() > 1000) {
            state.clicks.pollFirst();
        }
    }

    @EventHandler
    public void onSprint(PlayerToggleSprintEvent event) {
        this.state(event.getPlayer()).lastSprintToggle = System.currentTimeMillis();
    }

    private int cps(State state, long now) {
        while (!state.clicks.isEmpty() && now - state.clicks.peekFirst() > 1000) {
            state.clicks.pollFirst();
        }
        return state.clicks.size();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || !(event.getDamager() instanceof Player attacker)
                || (this.playersOnly && !(event.getEntity() instanceof Player))) {
            return;
        }
        var victim = event.getEntity();
        long now = System.currentTimeMillis();
        State state = this.state(attacker);

        // CPS part, 0..1. Clicking above the cap gives nothing more, an autoclicker gets nothing at all.
        int cps = this.cps(state, now);
        double cpsScore = cps > this.maxHuman ? 0 : Math.min(cps, this.cpsCap) / this.cpsCap;

        // skill part, 0..1
        Vector3 eye = attacker.add(0, attacker.getEyeHeight(), 0);
        Vector3 toTarget = victim.add(0, victim.getEyeHeight() * 0.75, 0).subtract(eye);
        double length = toTarget.length();
        double aim = 0;
        if (length > 0.01) {
            double dot = attacker.getDirectionVector().dot(toTarget.divide(length));
            double angle = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
            aim = Math.max(0, 1 - angle / this.aimMaxAngle);
        }
        Long last = state.lastHitOn.get(victim.getUniqueId());
        double timing = 0.5;
        if (last != null) {
            long gap = now - last;
            // the victim becomes hittable after 500 ms, the closer the hit to that moment the better
            timing = gap < 450 ? 0.3 : Math.max(0, 1 - (gap - 500) / 500.0);
        }
        double sprintReset = now - state.lastSprintToggle < 400 ? 1 : 0;
        double critical = !attacker.isOnGround() && attacker.fallDistance > 0 ? 1 : 0;
        double skill = this.sAim * aim + this.sTiming * timing + this.sSprint * sprintReset + this.sCrit * critical;

        double score = this.wCps * cpsScore + this.wSkill * skill;
        event.setKnockBack((float) (event.getKnockBack() * (this.kbMin + (this.kbMax - this.kbMin) * score)));
        event.setDamage((float) (event.getDamage() * (this.dmgMin + (this.dmgMax - this.dmgMin) * score)));

        state.lastHitOn.put(victim.getUniqueId(), now);
        if (state.lastHitOn.size() > 32) {
            state.lastHitOn.values().removeIf(t -> now - t > 10_000);
        }
        if (victim.getUniqueId().equals(state.comboTarget) && now - state.lastComboHit <= this.comboTimeout) {
            state.combo++;
        } else {
            state.comboTarget = victim.getUniqueId();
            state.combo = 1;
        }
        state.lastComboHit = now;
        if (victim instanceof Player target) {
            // being hit breaks the combo of the victim
            State other = this.states.get(target.getUniqueId());
            if (other != null) {
                other.combo = 0;
            }
        }
        if (!this.hudOff.contains(attacker.getUniqueId())) {
            attacker.sendActionBar("§6Комбо §ex" + state.combo + " §8| §fКПС §e" + cps
                    + " §8| §fСкилл §a" + Math.round(skill * 100) + "%");
        }
    }
}
