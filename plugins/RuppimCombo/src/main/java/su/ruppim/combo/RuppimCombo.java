package su.ruppim.combo;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;

public class RuppimCombo extends PluginBase {

    private ComboListener listener;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.listener = new ComboListener(getConfig());
        getServer().getPluginManager().registerEvents(this.listener, this);
        getLogger().info("RuppimCombo enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("combo")) {
            return false;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Только для игроков");
            return true;
        }
        boolean on = this.listener.toggleHud(player);
        player.sendMessage(on ? "§aКомбо-панель включена" : "§7Комбо-панель выключена");
        return true;
    }
}
