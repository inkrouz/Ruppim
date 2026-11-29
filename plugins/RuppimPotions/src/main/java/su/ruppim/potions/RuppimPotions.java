package su.ruppim.potions;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;

public class RuppimPotions extends PluginBase {

    private PotionAnvil anvil;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.anvil = new PotionAnvil(Math.max(0, getConfig().getInt("cost-levels", 5)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) {
            this.anvil.open(player);
        } else {
            sender.sendMessage("§cКоманда только для игроков");
        }
        return true;
    }
}
