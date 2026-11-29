package cn.nukkit.command.defaults;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandParameter;
import cn.nukkit.entity.effect.EffectType;

/** /nv - endless night vision, the same command turns it off. */
public class NightVisionCommand extends Command {

    public NightVisionCommand(String name) {
        super(name, "Бесконечное ночное зрение (вкл/выкл)", "/nv");
        this.setPermission("nukkit.command.nv");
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
        boolean enabled = !player.namedTag.getBoolean("ruppimNightVision");
        player.namedTag.putBoolean("ruppimNightVision", enabled);
        if (enabled) {
            player.applyEndlessNightVision();
        } else {
            player.removeEffect(EffectType.NIGHT_VISION);
        }
        player.sendMessage(enabled ? "§aНочное зрение включено" : "§eНочное зрение выключено");
        return true;
    }
}
