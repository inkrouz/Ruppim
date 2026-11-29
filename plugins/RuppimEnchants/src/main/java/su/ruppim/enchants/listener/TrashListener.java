package su.ruppim.enchants.listener;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.item.Item;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.nbt.tag.StringTag;
import su.ruppim.enchants.enchant.Ids;
import su.ruppim.enchants.util.Cooldowns;
import su.ruppim.enchants.util.Settings;

import java.util.*;

/** "Очистка": the chosen blocks mined with this tool are destroyed instead of dropping. */
public class TrashListener implements Listener {

    private static final String TAG = "ruppimTrash";

    private static final List<String> DEFAULT_BLOCKS = List.of(
            "cobblestone", "stone", "cobbled_deepslate", "deepslate", "dirt", "gravel", "sand", "sandstone",
            "andesite", "diorite", "granite", "tuff", "calcite", "netherrack", "basalt", "blackstone",
            "end_stone", "flint");

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("cobblestone", "Булыжник"), Map.entry("stone", "Камень"),
            Map.entry("cobbled_deepslate", "Дроблёный сланец"), Map.entry("deepslate", "Глубинный сланец"),
            Map.entry("dirt", "Земля"), Map.entry("gravel", "Гравий"), Map.entry("sand", "Песок"),
            Map.entry("sandstone", "Песчаник"), Map.entry("andesite", "Андезит"), Map.entry("diorite", "Диорит"),
            Map.entry("granite", "Гранит"), Map.entry("tuff", "Туф"), Map.entry("calcite", "Кальцит"),
            Map.entry("netherrack", "Незерак"), Map.entry("basalt", "Базальт"),
            Map.entry("blackstone", "Чернит"), Map.entry("end_stone", "Камень Края"), Map.entry("flint", "Кремень"));

    private final List<String> blocks = new ArrayList<>();

    public TrashListener(Settings settings) {
        List<String> configured = settings.list("blocks");
        for (String id : configured.isEmpty() ? DEFAULT_BLOCKS : configured) {
            this.blocks.add(id.contains(":") ? id : "minecraft:" + id);
        }
    }

    private static boolean enchanted(Item item) {
        return item != null && !item.isNull() && item.hasCompoundTag() && item.hasCustomEnchantment(Ids.TRASH);
    }

    private static Set<String> chosen(Item item) {
        Set<String> result = new LinkedHashSet<>();
        if (item.hasCompoundTag() && item.getNamedTag().contains(TAG)) {
            for (StringTag tag : item.getNamedTag().getList(TAG, StringTag.class).getAll()) {
                result.add(tag.data);
            }
        }
        return result;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        PlayerInteractEvent.Action action = event.getAction();
        if (action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK && action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.isSneaking() || !enchanted(player.getInventory().getItemInHand())) {
            return;
        }
        // the shovel or hoe must not change the block while the menu opens
        event.setCancelled();
        if (Cooldowns.tryUse("trash-menu", player.getUniqueId(), 700)) {
            this.open(player);
        }
    }

    /** @return false if the held item has no "Очистка" */
    public boolean open(Player player) {
        int slot = player.getInventory().getHeldItemIndex();
        Item tool = player.getInventory().getItem(slot);
        if (!enchanted(tool)) {
            return false;
        }
        Set<String> active = chosen(tool);
        FormWindowSimple form = new FormWindowSimple("§lОчистка",
                "§a✔ светится§7 - не выпадает при добыче\n§8✖ серое§7 - добывается как обычно\nНажмите, чтобы переключить.");
        for (String id : this.blocks) {
            String name = NAMES.getOrDefault(id.replace("minecraft:", ""), id.replace("minecraft:", ""));
            form.addButton(new ElementButton(active.contains(id) ? "§a§l✔ " + name + " ✔" : "§8✖ " + name));
        }
        Item snapshot = tool.clone();
        form.addHandler((who, formId) -> {
            if (who != player || form.wasClosed() || !(form.getResponse() instanceof FormResponseSimple response)) {
                return;
            }
            int index = response.getClickedButtonId();
            Item current = player.getInventory().getItem(slot);
            if (index < 0 || index >= this.blocks.size() || player.getInventory().getHeldItemIndex() != slot
                    || !current.equals(snapshot, true, true)) {
                return;
            }
            Set<String> updated = chosen(current);
            if (!updated.remove(this.blocks.get(index))) {
                updated.add(this.blocks.get(index));
            }
            CompoundTag tag = current.getNamedTag();
            ListTag<StringTag> list = new ListTag<>(TAG);
            updated.forEach(id -> list.add(new StringTag("", id)));
            tag.putList(TAG, list);
            current.setNamedTag(tag);
            player.getInventory().setItem(slot, current);
            // stay in the menu to switch several blocks
            this.open(player);
        });
        player.showFormWindow(form);
        return true;
    }

    // HIGH: filtered before the magnet (MONITOR) takes the drops
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Item tool = event.getItem();
        if (event.getPlayer().isCreative() || !enchanted(tool)) {
            return;
        }
        Set<String> active = chosen(tool);
        if (!active.isEmpty()) {
            event.setDrops(Arrays.stream(event.getDrops())
                    .filter(drop -> !active.contains(drop.getNamespaceId()))
                    .toArray(Item[]::new));
        }
    }
}
