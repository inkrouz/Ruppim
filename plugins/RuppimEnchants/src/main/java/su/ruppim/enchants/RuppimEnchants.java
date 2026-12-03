package su.ruppim.enchants;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentType;
import cn.nukkit.inventory.CustomBooks;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.registry.Registries;
import su.ruppim.enchants.enchant.*;
import su.ruppim.enchants.anvil.AnvilMenus;
import su.ruppim.enchants.listener.BlockListener;
import su.ruppim.enchants.listener.ChanceListener;
import su.ruppim.enchants.listener.TrashListener;
import su.ruppim.enchants.listener.VacuumTask;
import su.ruppim.enchants.listener.MoveListener;
import su.ruppim.enchants.listener.ProjectileListener;
import su.ruppim.enchants.util.ItemFilter;
import su.ruppim.enchants.util.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * All Ruppim enchantments: the custom ones and the vanilla ones with raised levels.
 * Everything is configured in plugins/RuppimEnchants/config.yml.
 */
public class RuppimEnchants extends PluginBase {

    private static final String[] VANILLA = {
            "protection", "fire_protection", "blast_protection", "projectile_protection", "feather_falling",
            "thorns", "respiration", "depth_strider", "sharpness", "smite", "bane_of_arthropods", "knockback",
            "fire_aspect", "looting", "efficiency", "fortune", "unbreaking", "power", "punch", "flame"
    };

    private final Set<String> enabled = new HashSet<>();

    public boolean isEnabled(String key) {
        return this.enabled.contains(key);
    }

    public Settings custom(String key) {
        return new Settings(getConfig(), "custom." + key);
    }

    private TrashListener trash;
    private AnvilMenus anvilMenus;

    @Override
    public void onDisable() {
        if (this.anvilMenus != null) {
            this.anvilMenus.closeAll();
        }
    }

    private Settings trashSettings() {
        return custom("trash");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player) || this.trash == null || !this.trash.open(player)) {
            sender.sendMessage("§eВозьмите в руку инструмент с чаром «Очистка»");
        }
        return true;
    }

    @Override
    public void onLoad() {
        saveDefaultConfig();
        this.registerVanilla();
        this.registerCustom();
    }

    private void registerVanilla() {
        for (String name : VANILLA) {
            String section = "vanilla." + name;
            if (!getConfig().exists(section)) {
                continue;
            }
            Settings settings = new Settings(getConfig(), section);
            if (!settings.bool("enabled", true)) {
                continue;
            }
            try {
                Enchantment base = Enchantment.get(name);
                if (base == null) {
                    getLogger().warning("Unknown vanilla enchantment: " + name);
                    continue;
                }
                List<Integer> levels = settings.ints("book-levels");
                if (levels.isEmpty()) {
                    continue;
                }
                CustomBooks.register(base.getId(), levels.stream().mapToInt(Integer::intValue).toArray(),
                        ItemFilter.parse(settings.list("items")));
                for (int level : levels) {
                    Item book = Item.get(Item.ENCHANTED_BOOK);
                    book.addEnchantment(Enchantment.get(name).setLevel(level, false));
                    Registries.CREATIVE_ITEM.register(book);
                }
            } catch (Exception e) {
                getLogger().error("Failed to register the vanilla enchantment " + name, e);
            }
        }
    }

    private void register(String key, RuppimEnchantment enchantment) {
        Settings settings = custom(key);
        if (!settings.bool("enabled", true)) {
            return;
        }
        try {
            Registries.ENCHANTMENT.registerCustom(enchantment, false);
            this.enabled.add(key);
            for (int level = 1; level <= enchantment.getMaxLevel(); level++) {
                Item book = Item.get(Item.ENCHANTED_BOOK);
                book.addEnchantment(Enchantment.get(enchantment.getIdentifier().toString()).setLevel(level));
                Registries.CREATIVE_ITEM.register(book);
            }
        } catch (Exception e) {
            getLogger().error("Failed to register the enchantment " + key, e);
        }
    }

    private void registerCustom() {
        this.register("trash", new RuppimEnchantment(Ids.TRASH, "Очистка", EnchantmentType.DIGGER, trashSettings(), 1, "RARE") {
            @Override
            public boolean canEnchant(Item item) {
                // works with a config.yml that has no "trash" section yet
                return item.isPickaxe() || item.isShovel() || item.isAxe() || item.isHoe();
            }
        });
        this.register("vacuum", new VacuumEnchantment(custom("vacuum")));
        this.register("chance", new ChanceEnchantment(custom("chance")));
        this.register("drill", new RuppimEnchantment(Ids.DRILL, "Бур", EnchantmentType.DIGGER, custom("drill"), 2, "RARE"));
        this.register("magnet", new RuppimEnchantment(Ids.MAGNET, "Магнит", EnchantmentType.DIGGER, custom("magnet"), 1, "RARE"));
        this.register("auto_smelt", new RuppimEnchantment(Ids.AUTO_SMELT, "Автопереплавка", EnchantmentType.DIGGER, custom("auto_smelt"), 1, "RARE"));
        this.register("poison", new PoisonEnchantment(custom("poison")));
        this.register("teleport", new RuppimEnchantment(Ids.TELEPORT, "Телепорт", EnchantmentType.ALL, custom("teleport"), 1, "RARE"));
        this.register("protector", new RuppimEnchantment(Ids.PROTECTOR, "Защитник", EnchantmentType.DIGGER, custom("protector"), 1, "RARE"));
        this.register("farmer", new RuppimEnchantment(Ids.FARMER, "Фермер", EnchantmentType.DIGGER, custom("farmer"), 1, "RARE"));
        this.register("lumberjack", new RuppimEnchantment(Ids.LUMBERJACK, "Лесник", EnchantmentType.DIGGER, custom("lumberjack"), 1, "RARE"));
        this.register("lavawalker", new RuppimEnchantment(Ids.LAVAWALKER, "Лаваход", EnchantmentType.ARMOR_FEET, custom("lavawalker"), 2, "RARE"));
    }

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(new BlockListener(this), this);
        if (isEnabled("trash")) {
            this.trash = new TrashListener(custom("trash"));
            getServer().getPluginManager().registerEvents(this.trash, this);
        }
        if (isEnabled("chance")) {
            getServer().getPluginManager().registerEvents(new ChanceListener(), this);
        }
        if (isEnabled("vacuum")) {
            getServer().getScheduler().scheduleRepeatingTask(this, new VacuumTask(custom("vacuum")), 1);
        }
        if (getConfig().getBoolean("anvil-menu.enabled", true)) {
            this.anvilMenus = new AnvilMenus(this, getConfig().getInt("anvil-menu.open-delay-ticks", 8));
            getServer().getPluginManager().registerEvents(this.anvilMenus, this);
        }
        getServer().getPluginManager().registerEvents(new ProjectileListener(this), this);
        getServer().getPluginManager().registerEvents(new MoveListener(this), this);
        getLogger().info("RuppimEnchants enabled, custom enchantments: " + this.enabled);
    }
}
