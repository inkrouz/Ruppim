package cn.nukkit.ruppim;

import cn.nukkit.Server;
import cn.nukkit.entity.item.EntityItem;
import cn.nukkit.level.Level;
import cn.nukkit.plugin.InternalPlugin;
import cn.nukkit.scheduler.Task;
import lombok.extern.log4j.Log4j2;

/** Merges the dropped items of every world in one pass, the plan is made in C++ (c++.yml: items.batch-merge). */
@Log4j2
public final class NativeItemMerger extends Task {

    private final Server server;
    private final int maxItems;

    private NativeItemMerger(Server server, int maxItems) {
        this.server = server;
        this.maxItems = maxItems;
    }

    public static void start(Server server) {
        NativeSettings settings = NativeSettings.get();
        if (!settings.batchMerge || Optimization.itemMergeRadius() <= 0) {
            return;
        }
        server.getScheduler().scheduleRepeatingTask(InternalPlugin.INSTANCE,
                new NativeItemMerger(server, settings.batchMergeMaxItems), settings.batchMergeInterval);
    }

    @Override
    public void onRun(int currentTick) {
        for (Level level : this.server.getLevels().values()) {
            // a world without players does not need it: nobody sees the items
            if (level.getPlayers().isEmpty()) {
                continue;
            }
            try {
                EntityItem.mergeAll(level, this.maxItems);
            } catch (Exception e) {
                log.warn("Item merge failed in {}", level.getFolderName(), e);
            }
        }
    }
}
