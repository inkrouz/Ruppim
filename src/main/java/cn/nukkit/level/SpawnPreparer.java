package cn.nukkit.level;

import cn.nukkit.plugin.InternalPlugin;
import cn.nukkit.scheduler.Task;

/** Generates the 3x3 chunks around the world spawn and then runs the action (at most after 15 seconds). */
public final class SpawnPreparer {

    private SpawnPreparer() {
    }

    public static void prepare(Level level, Runnable whenReady) {
        int chunkX = level.getSpawnLocation().getFloorX() >> 4;
        int chunkZ = level.getSpawnLocation().getFloorZ() >> 4;
        level.getServer().getScheduler().scheduleRepeatingTask(InternalPlugin.INSTANCE, new Task() {
            private int runs;

            @Override
            public void onRun(int currentTick) {
                if (level.getProvider() == null) {
                    this.cancel();
                    return;
                }
                boolean ready = true;
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        ready &= level.populateChunk(chunkX + x, chunkZ + z);
                    }
                }
                if (ready || ++this.runs >= 150) {
                    this.cancel();
                    whenReady.run();
                }
            }
        }, 2);
    }
}
