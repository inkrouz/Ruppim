package cn.nukkit.command.defaults;

import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandEnum;
import cn.nukkit.command.data.CommandParameter;
import cn.nukkit.ruppim.ItemCleaner;

import java.util.List;

/** /itemclear - how many items lie around; /itemclear now - cleanup with the usual warning. */
public class ItemClearCommand extends Command {

    public ItemClearCommand(String name) {
        super(name, "Автоочистка предметов", "/itemclear [now]");
        this.setPermission("nukkit.command.itemclear");
        this.commandParameters.clear();
        this.commandParameters.put("default", new CommandParameter[]{
                CommandParameter.newEnum("action", true, new CommandEnum("ItemClearAction", List.of("now")))
        });
    }

    @Override
    public boolean execute(CommandSender sender, String commandLabel, String[] args) {
        if (!this.testPermission(sender)) {
            return true;
        }
        ItemCleaner cleaner = ItemCleaner.get();
        if (cleaner == null) {
            sender.sendMessage("§cОчистка выключена в ItemCleaner/config.yml");
        } else if (args.length > 0 && args[0].equalsIgnoreCase("now")) {
            cleaner.clearSoon();
        } else {
            sender.sendMessage("§fПредметов на земле: §e" + cleaner.count() + "§f / " + cleaner.getMaxItems());
        }
        return true;
    }
}
