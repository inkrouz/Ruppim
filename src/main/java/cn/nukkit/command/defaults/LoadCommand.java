package cn.nukkit.command.defaults;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandEnum;
import cn.nukkit.command.data.CommandParameter;

import java.util.List;
import java.util.Map;

/** /load structure &lt;name&gt; - builds the ancient city or the trial chambers where the operator stands. */
public class LoadCommand extends Command {

    private static final Map<String, String> NAMES = Map.of(
            "ancient_city", "ancient_city", "warden_city", "ancient_city",
            "trial_chambers", "trial_chambers", "copper_dungeon", "trial_chambers");

    public LoadCommand(String name) {
        super(name, "Построить структуру там, где вы стоите", "/load structure <ancient_city|trial_chambers>");
        this.setPermission("nukkit.command.load");
        this.commandParameters.clear();
        this.commandParameters.put("default", new CommandParameter[]{
                CommandParameter.newEnum("type", new CommandEnum("LoadType", List.of("structure"))),
                CommandParameter.newEnum("name", new CommandEnum("LoadStructureName",
                        List.of("ancient_city", "trial_chambers", "warden_city", "copper_dungeon")))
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
        String name = args.length == 2 && args[0].equalsIgnoreCase("structure")
                ? NAMES.get(args[1].toLowerCase()) : null;
        if (name == null) {
            sender.sendMessage("§cИспользование: " + this.getUsage());
            return true;
        }
        boolean started = player.getLevel().getStructureManager().load(name,
                player.getFloorX(), player.getFloorY(), player.getFloorZ(), message -> {
                    if (player.isOnline()) {
                        player.sendMessage(message);
                    }
                });
        player.sendMessage(started
                ? "§aНачинаю строить " + name + ". Блоки вокруг будут удалены."
                : "§cНе удалось начать: возможно, ещё строится предыдущая структура");
        return true;
    }
}
