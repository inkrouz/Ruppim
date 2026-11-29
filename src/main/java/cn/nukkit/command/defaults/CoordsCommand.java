package cn.nukkit.command.defaults;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandParameter;

/** /coords - shows or hides the coordinates for the player. */
public class CoordsCommand extends Command {

    public CoordsCommand(String name) {
        super(name, "Включить или выключить показ координат", "/coords");
        this.setPermission("nukkit.command.coords");
        this.commandParameters.clear();
        this.commandParameters.put("default", new CommandParameter[0]);
    }

    @Override
    public boolean execute(CommandSender sender, String commandLabel, String[] args) {
        if (!this.testPermission(sender)) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cКоманда только для игроков");
            return true;
        }
        boolean enabled = !player.namedTag.getBoolean("ruppimCoords");
        player.namedTag.putBoolean("ruppimCoords", enabled);
        player.sendGameRules();
        player.sendMessage(enabled ? "§aКоординаты включены" : "§eКоординаты выключены");
        return true;
    }
}
