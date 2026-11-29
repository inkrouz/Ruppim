package cn.nukkit.command.defaults;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandParamType;
import cn.nukkit.command.data.CommandParameter;
import cn.nukkit.item.Item;
import cn.nukkit.utils.ItemBan;

/** /itemban and /itemunban - ban the item in the hand everywhere (owner only). */
public class ItemBanCommand extends Command {

    private final boolean unban;

    public ItemBanCommand(String name, boolean unban) {
        super(name, unban ? "Разбанить предмет" : "Забанить предмет в руке полностью",
                unban ? "/itemunban [id]" : "/itemban [list|owner add|owner remove|owner list] [ник]");
        this.unban = unban;
        this.commandParameters.clear();
        if (unban) {
            this.commandParameters.put("default", new CommandParameter[]{
                    CommandParameter.newType("id", true, CommandParamType.STRING)});
        } else {
            this.commandParameters.put("default", new CommandParameter[]{
                    CommandParameter.newType("action", true, CommandParamType.STRING),
                    CommandParameter.newType("sub", true, CommandParamType.STRING),
                    CommandParameter.newType("name", true, CommandParamType.STRING)});
        }
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (!ItemBan.isOwner(sender)) {
            sender.sendMessage("§cЭту команду может использовать только владелец сервера");
            return true;
        }
        if (this.unban) {
            if (args.length == 0) {
                sender.sendMessage("§eЗабанено: §f" + (ItemBan.list().isEmpty() ? "ничего" : String.join(", ", ItemBan.list())));
                sender.sendMessage("§7Разбан: /itemunban <id>");
                return true;
            }
            String key = args[0].contains(":") ? args[0] : "minecraft:" + args[0];
            sender.sendMessage(ItemBan.unban(key) ? "§aПредмет разбанен: " + key : "§cТакого предмета нет в бане: " + key);
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("list")) {
            sender.sendMessage("§eЗабанено: §f" + (ItemBan.list().isEmpty() ? "ничего" : String.join(", ", ItemBan.list())));
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("owner")) {
            if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
                sender.sendMessage("§eВладельцы: §f" + (ItemBan.owners().isEmpty() ? "не заданы (команду могут операторы)" : String.join(", ", ItemBan.owners())));
            } else if (args.length == 3 && args[1].equalsIgnoreCase("add")) {
                ItemBan.addOwner(args[2]);
                sender.sendMessage("§aВладелец добавлен: " + args[2]);
            } else if (args.length == 3 && args[1].equalsIgnoreCase("remove")) {
                ItemBan.removeOwner(args[2]);
                sender.sendMessage("§aВладелец удалён: " + args[2]);
            } else {
                sender.sendMessage("§c/itemban owner add|remove <ник> | /itemban owner list");
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cВозьмите предмет в руку в игре или используйте /itemban list");
            return true;
        }
        Item hand = player.getInventory().getItemInHand();
        if (hand.isNull()) {
            player.sendMessage("§cВозьмите предмет в руку");
            return true;
        }
        String key = ItemBan.keyOf(hand);
        if (ItemBan.ban(hand)) {
            player.sendMessage("§aПредмет забанен полностью: §f" + key + " §7(разбан: /itemunban " + key + ")");
            if (!ItemBan.ownersConfigured()) {
                player.sendMessage("§eВладельцы не заданы, команду могут все операторы. Задайте: /itemban owner add <ник>");
            }
        } else {
            player.sendMessage("§eЭтот предмет уже забанен: " + key);
        }
        return true;
    }
}
