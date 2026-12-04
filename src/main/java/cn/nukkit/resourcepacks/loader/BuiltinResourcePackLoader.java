package cn.nukkit.resourcepacks.loader;

import cn.nukkit.Nukkit;
import cn.nukkit.resourcepacks.ResourcePack;
import cn.nukkit.resourcepacks.ZippedResourcePack;
import lombok.extern.log4j.Log4j2;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads the resource packs bundled inside the core jar.
 */
@Log4j2
public class BuiltinResourcePackLoader implements ResourcePackLoader {

    private static final List<String> NAMES = List.of("ruppim_icons.mcpack", "RuppimAnvilUI.mcpack");

    @Override
    public List<ResourcePack> loadPacks() {
        List<ResourcePack> packs = new ArrayList<>();
        for (String name : NAMES) {
            ResourcePack pack = load(name);
            if (pack != null) {
                packs.add(pack);
            }
        }
        return packs;
    }

    private static ResourcePack load(String name) {
        try (InputStream stream = BuiltinResourcePackLoader.class.getClassLoader().getResourceAsStream(name)) {
            if (stream == null) {
                log.warn("Built-in resource pack {} is missing from the jar", name);
                return null;
            }
            Path folder = Path.of(Nukkit.DATA_PATH, ".ruppim");
            Files.createDirectories(folder);
            Path file = folder.resolve(name);
            Files.copy(stream, file, StandardCopyOption.REPLACE_EXISTING);
            ResourcePack pack = new ZippedResourcePack(file.toFile());
            log.info("Ruppim built-in resource pack loaded: {} v{}", pack.getPackName(), pack.getPackVersion());
            return pack;
        } catch (Exception e) {
            log.error("Unable to load built-in resource pack {}", name, e);
            return null;
        }
    }
}
