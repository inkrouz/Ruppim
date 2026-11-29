package su.ruppim.enchants.enchant;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.entity.effect.Effect;
import cn.nukkit.entity.effect.EffectType;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Ruppim custom enchantment "Яд".
 */
public class EnchantmentPoison extends Enchantment {

    public static final String IDENTIFIER = "ruppim:poison";

    public EnchantmentPoison() {
        super(IDENTIFIER, "Яд", EnchantmentRarity.RARE, EnchantmentType.SWORD);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.isSword();
    }

    private static final int CHANCE_PERCENT = 10;
    private static final long COOLDOWN_MILLIS = 7000;
    private static final Map<UUID, Long> LAST_USE = new ConcurrentHashMap<>();

    /** 10% chance to put Wither V on the victim for 4 seconds, 7 seconds cooldown per attacker. */
    @Override
    public void doPostAttack(Entity attacker, Entity entity) {
        if (!(attacker instanceof Player player) || !(entity instanceof EntityLiving) || !entity.isAlive()
                || !player.getInventory().getItemInHand().isSword()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_USE.get(player.getUniqueId());
        if ((last != null && now - last < COOLDOWN_MILLIS) || ThreadLocalRandom.current().nextInt(100) >= CHANCE_PERCENT) {
            return;
        }
        LAST_USE.put(player.getUniqueId(), now);
        Effect effect = Effect.get(EffectType.WITHER);
        effect.setAmplifier(4);
        effect.setDuration(4 * 20);
        entity.addEffect(effect);
    }
}
