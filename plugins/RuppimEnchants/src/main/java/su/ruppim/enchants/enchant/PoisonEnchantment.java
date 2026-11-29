package su.ruppim.enchants.enchant;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.entity.effect.Effect;
import cn.nukkit.entity.effect.EffectType;
import cn.nukkit.item.enchantment.EnchantmentType;
import su.ruppim.enchants.util.Cooldowns;
import su.ruppim.enchants.util.Settings;

import java.util.concurrent.ThreadLocalRandom;

/** "Яд": a chance to put Wither on the victim (chance, cooldown, strength and duration are configurable). */
public class PoisonEnchantment extends RuppimEnchantment {

    public PoisonEnchantment(Settings settings) {
        super(Ids.POISON, "Яд", EnchantmentType.SWORD, settings, 1, "RARE");
    }

    @Override
    public void doPostAttack(Entity attacker, Entity entity) {
        if (!(attacker instanceof Player player) || !(entity instanceof EntityLiving) || !entity.isAlive()
                || !this.canEnchant(player.getInventory().getItemInHand())) {
            return;
        }
        if (ThreadLocalRandom.current().nextInt(100) >= this.settings.integer("chance-percent", 10)
                || !Cooldowns.tryUse("poison", player.getUniqueId(), this.settings.lng("cooldown-ms", 7000))) {
            return;
        }
        Effect effect = Effect.get(EffectType.WITHER);
        effect.setAmplifier(this.settings.integer("amplifier", 4));
        effect.setDuration(this.settings.integer("duration-seconds", 4) * 20);
        entity.addEffect(effect);
    }
}
