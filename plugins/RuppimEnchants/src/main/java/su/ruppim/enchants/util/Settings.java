package su.ruppim.enchants.util;

import cn.nukkit.utils.Config;

import java.util.List;

/** Reads the values of one section of config.yml. */
public final class Settings {

    private final Config config;
    private final String prefix;

    public Settings(Config config, String section) {
        this.config = config;
        this.prefix = section + ".";
    }

    public boolean bool(String key, boolean def) {
        return this.config.getBoolean(this.prefix + key, def);
    }

    public int integer(String key, int def) {
        return this.config.getInt(this.prefix + key, def);
    }

    public long lng(String key, long def) {
        return this.config.getLong(this.prefix + key, def);
    }

    public double dbl(String key, double def) {
        return this.config.getDouble(this.prefix + key, def);
    }

    public String str(String key, String def) {
        return this.config.getString(this.prefix + key, def);
    }

    public List<String> list(String key) {
        return this.config.getStringList(this.prefix + key);
    }

    public List<Integer> ints(String key) {
        return this.config.getIntegerList(this.prefix + key);
    }
}
