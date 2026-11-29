package cn.nukkit.ruppim;

import cn.nukkit.Server;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.item.EntityItem;
import cn.nukkit.level.Level;
import cn.nukkit.plugin.InternalPlugin;
import cn.nukkit.scheduler.Task;
import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;
import lombok.extern.log4j.Log4j2;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Removes dropped items when there are too many of them. Configured in ItemCleaner/config.yml. */
@Log4j2
public final class ItemCleaner extends Task {

    private static final String DEFAULT_CONFIG = """
            # Автоочистка предметов на земле. После изменений перезапустите сервер.
            enabled: true
            # очистка начинается, когда во всех мирах вместе набралось столько предметов
            # (учитываются предметы в загруженных чанках)
            max-items: 5000
            # за сколько секунд предупредить игроков
            warning-seconds: 10
            # как часто проверять количество (в секундах)
            check-interval-seconds: 5
            # amount - считать каждый предмет (стопка из 64 = 64), stacks - считать стопки как 1
            count-mode: amount
            # миры (имена папок), где ничего не удаляется
            ignored-worlds: []
            # {seconds} - секунды до очистки, {count} - количество предметов
            warning-message: "§e[Очистка] §fНа земле {count} предметов. Через §c{seconds} §fсекунд все предметы на земле будут удалены!"
            done-message: "§e[Очистка] §fУдалено предметов: §a{count}"
            """;

    private final Server server;
    private final int maxItems;
    private final int warningSeconds;
    private final int interval;
    private final List<String> ignored;
    private final String warningMessage;
    private final String doneMessage;

    private final boolean countStacks;

    private static ItemCleaner instance;

    private int sinceCheck;
    /** seconds left before the cleanup, -1 when none is planned */
    private int countdown = -1;

    private ItemCleaner(Server server, ConfigSection config) {
        this.server = server;
        this.maxItems = Math.max(1, config.getInt("max-items", 5000));
        this.warningSeconds = Math.max(0, config.getInt("warning-seconds", 10));
        this.interval = Math.max(1, config.getInt("check-interval-seconds", 5));
        this.countStacks = "stacks".equalsIgnoreCase(config.getString("count-mode", "amount"));
        this.ignored = config.getStringList("ignored-worlds");
        this.warningMessage = config.getString("warning-message", "Items will be removed in {seconds} s");
        this.doneMessage = config.getString("done-message", "Removed items: {count}");
    }

    public static void start(Server server) {
        File file = new File(server.getDataPath() + "ItemCleaner", "config.yml");
        try {
            if (!file.exists()) {
                Files.createDirectories(file.getParentFile().toPath());
                Files.writeString(file.toPath(), DEFAULT_CONFIG, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            log.error("Could not create {}", file, e);
            return;
        }
        ConfigSection config = new Config(file, Config.YAML).getRootSection();
        // an unreadable config must never delete anything
        if (!config.getBoolean("enabled", false)) {
            return;
        }
        instance = new ItemCleaner(server, config);
        server.getScheduler().scheduleRepeatingTask(InternalPlugin.INSTANCE, instance, 20);
        log.info("ItemCleaner is on: limit {} items, config {}", instance.maxItems, file.getAbsolutePath());
    }

    /** @return the running cleaner, or null if it is disabled in the config */
    public static ItemCleaner get() {
        return instance;
    }

    public int count() {
        return this.count(this.items());
    }

    public int getMaxItems() {
        return this.maxItems;
    }

    /** Starts the warning countdown now (used by /itemclear now). */
    public void clearSoon() {
        if (this.countdown == -1) {
            this.announce(this.count());
        }
    }

    private int count(List<EntityItem> items) {
        return this.countStacks ? items.size()
                : items.stream().mapToInt(e -> e.getItem() == null ? 0 : e.getItem().getCount()).sum();
    }

    private void announce(int count) {
        this.countdown = this.warningSeconds;
        this.server.broadcastMessage(this.warningMessage
                .replace("{seconds}", String.valueOf(this.warningSeconds))
                .replace("{count}", String.valueOf(count)));
    }

    private List<EntityItem> items() {
        List<EntityItem> result = new ArrayList<>();
        for (Level level : this.server.getLevels().values()) {
            if (this.ignored.contains(level.getFolderName())) {
                continue;
            }
            for (Entity entity : level.getEntities()) {
                if (entity instanceof EntityItem item && !item.closed) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    @Override
    public void onRun(int currentTick) {
        if (this.countdown > 0) {
            this.countdown--;
        } else if (this.countdown == -1) {
            if (++this.sinceCheck < this.interval) {
                return;
            }
            this.sinceCheck = 0;
            int count = this.count();
            if (count < this.maxItems) {
                return;
            }
            this.announce(count);
        }
        if (this.countdown == 0) {
            List<EntityItem> items = this.items();
            int removed = this.count(items);
            items.forEach(Entity::close);
            this.countdown = -1;
            this.server.broadcastMessage(this.doneMessage.replace("{count}", String.valueOf(removed)));
        }
    }
}
