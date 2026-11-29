package cn.nukkit.command.defaults;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandEnum;
import cn.nukkit.command.data.CommandParameter;
import cn.nukkit.level.structure.StructureManager;
import cn.nukkit.math.BlockVector3;

import java.util.List;

/** /locate structure &lt;name&gt; - finds the nearest structure in the current world. */
public class LocateCommand extends Command {

    public LocateCommand(String name) {
        super(name, "Найти ближайшую структуру", "/locate structure <название>");
        this.setPermission("nukkit.command.locate");
        this.commandParameters.clear();
        this.commandParameters.put("default", new CommandParameter[]{
                CommandParameter.newEnum("type", new CommandEnum("LocateType", List.of("structure"))),
                CommandParameter.newEnum("name", new CommandEnum("StructureName", StructureManager.NAMES))
        });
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
        if (args.length != 2 || !args[0].equalsIgnoreCase("structure")) {
            sender.sendMessage("§cИспользование: /locate structure <название>");
            return true;
        }
        String wanted = args[1].toLowerCase().replace("minecraft:", "");
        if (!StructureManager.NAMES.contains(wanted)) {
            sender.sendMessage("§cНет такой структуры. Доступны: §f" + String.join(", ", StructureManager.NAMES));
            return true;
        }
        BlockVector3 found = player.getLevel().getStructureManager()
                .locate(wanted, player.getFloorX(), player.getFloorZ());
        if (found == null) {
            sender.sendMessage("§eПоблизости такой структуры нет в этом измерении");
            return true;
        }
        int distance = (int) Math.hypot(found.x - player.x, found.z - player.z);
        sender.sendMessage("§a" + wanted + "§f: X " + found.x + ", Z " + found.z + " §7(" + distance + " блоков)");
        return true;
    }
}
