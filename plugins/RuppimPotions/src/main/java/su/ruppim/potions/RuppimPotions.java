package su.ruppim.potions;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class RuppimPotions extends PluginBase {

    private final Map<UUID, AnvilMenu> menus = new HashMap<>();
    private int cost;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.cost = Math.max(0, getConfig().getInt("cost-levels", 5));
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(this.menus.keySet())) {
            getServer().getPlayer(id).ifPresent(this::close);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) {
            this.open(player);
        } else {
            sender.sendMessage("§cКоманда только для игроков");
        }
        return true;
    }

    private void open(Player player) {
        if (!player.isAlive()) {
            return;
        }
        this.close(player);
        // above the head: close enough for the client and out of sight
        Vector3 at = player.floor().add(0, 3, 0);
        if (at.y >= player.getLevel().getMaxBlockY()) {
            at = player.floor().add(0, -2, 0);
        }
        AnvilMenu menu = new AnvilMenu(player, new AnvilMenu.Holder(at), this.cost);
        this.menus.put(player.getUniqueId(), menu);
        menu.sendChest();
        // the client needs a moment to create the chest before its window can open
        getServer().getScheduler().scheduleDelayedTask(this, () -> {
            if (this.menus.get(player.getUniqueId()) == menu && player.isOnline()
                    && player.addWindow(menu) == -1) {
                this.menus.remove(player.getUniqueId());
                menu.restoreBlock();
                player.sendMessage("§cНе удалось открыть меню, закройте инвентарь и повторите");
            }
        }, 5);
    }

    AnvilMenu menuOf(Player player) {
        return this.menus.get(player.getUniqueId());
    }

    void close(Player player) {
        AnvilMenu menu = this.menus.remove(player.getUniqueId());
        if (menu == null) {
            return;
        }
        if (player.getWindowId(menu) != -1) {
            player.removeWindow(menu);
        } else {
            menu.restoreBlock();
        }
    }

    void forget(Player player) {
        this.menus.remove(player.getUniqueId());
    }
}
