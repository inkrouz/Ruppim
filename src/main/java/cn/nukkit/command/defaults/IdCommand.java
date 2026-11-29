package cn.nukkit.command.defaults;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.CommandParamType;
import cn.nukkit.command.data.CommandParameter;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.registry.Registries;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** /id - shows the held item; /id &lt;part of a name&gt; searches the items. */
public class IdCommand extends Command {

    private static final int MAX_RESULTS = 20;

    public IdCommand(String name) {
        super(name, "Показать ID предметов", "/id [часть названия]");
        this.setPermission("nukkit.command.id");
        this.commandParameters.clear();
        this.commandParameters.put("default", new CommandParameter[]{
                CommandParameter.newType("search", true, CommandParamType.STRING)
        });
    }

    private static String describe(Item item) {
        return "§f" + item.getName() + " §7- §a" + item.getNamespaceId()
                + " §7(ID " + item.getId() + ":" + item.getDamage() + ")";
    }

    @Override
    public boolean execute(CommandSender sender, String commandLabel, String[] args) {
        if (!this.testPermission(sender)) {
            return true;
        }
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cИспользование: /id <название>");
                return true;
            }
            Item item = player.getInventory().getItemInHand();
            if (item.isNull()) {
                sender.sendMessage("§eВозьмите предмет в руку или напишите /id <название>");
                return true;
            }
            sender.sendMessage(describe(item));
            for (Enchantment enchantment : item.getEnchantments()) {
                sender.sendMessage("§7 чар: §b" + enchantment.getIdentifier() + " §7ур. " + enchantment.getLevel());
            }
            return true;
        }

        String wanted = String.join("_", args).toLowerCase(Locale.ROOT);
        Set<String> found = new LinkedHashSet<>();
        for (Item item : Registries.CREATIVE_ITEM.get().getItems()) {
            String id = item.getNamespaceId();
            if (id.contains(wanted) || item.getName().toLowerCase(Locale.ROOT).replace(' ', '_').contains(wanted)) {
                found.add(describe(item));
                if (found.size() >= MAX_RESULTS) {
                    break;
                }
            }
        }
        if (found.isEmpty()) {
            sender.sendMessage("§eНичего не найдено (названия на английском, например /id diamond)");
        } else {
            found.forEach(sender::sendMessage);
        }
        return true;
    }
}
