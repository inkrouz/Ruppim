package cn.nukkit.inventory;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;
import cn.nukkit.registry.Registries;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

/** Diagnostic: runs the anvil recipe on the same data the players use and reports what comes out. */
public class CustomAnvilRecipeDiagnosticTest {

    private final List<String> report = new ArrayList<>();

    private static final class Drill extends Enchantment {
        Drill() {
            super("ruppim:drill", "Бур", EnchantmentRarity.RARE, EnchantmentType.DIGGER);
        }

        @Override
        public int getMaxLevel() {
            return 2;
        }

        @Override
        public boolean canEnchant(Item item) {
            return item.isPickaxe() || item.isShovel();
        }
    }

    private <T> T step(String name, Callable<T> body) {
        try {
            T value = body.call();
            this.report.add(name + " = " + value);
            return value;
        } catch (Throwable t) {
            StackTraceElement at = t.getStackTrace().length > 0 ? t.getStackTrace()[0] : null;
            this.report.add(name + " THREW " + t.getClass().getSimpleName() + ": " + t.getMessage() + " @ " + at);
            return null;
        }
    }

    private static String show(CustomAnvilRecipe.Result r) {
        if (r == null) {
            return "null";
        }
        return r.item().getNamespaceId() + " cost=" + r.cost() + " nbt=" + r.item().getNamedTag();
    }

    @TestFactory
    public Stream<DynamicTest> diagnose() {
        this.step("init BLOCK_TO_ITEM", () -> { Registries.BLOCK_TO_ITEM.init(); return "ok"; });
        this.step("init EFFECT", () -> { Registries.EFFECT.init(); return "ok"; });
        this.step("init POTION", () -> { Registries.POTION.init(); return "ok"; });
        this.step("init ENCHANTMENT", () -> { Registries.ENCHANTMENT.init(); return "ok"; });
        this.step("init BLOCK", () -> { Registries.BLOCK.init(); return "ok"; });
        this.step("init GlobalBlockPalette", () -> { cn.nukkit.level.GlobalBlockPalette.init(); return "ok"; });
        this.step("init RuntimeItems", () -> { cn.nukkit.item.RuntimeItems.init(); return "ok"; });
        this.step("init ITEM_LEGACY", () -> { Registries.ITEM_LEGACY.init(); return "ok"; });
        this.step("init ITEM", () -> { Registries.ITEM.init(); return "ok"; });

        this.step("fake Server", () -> {
            java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
            Object server = unsafe.allocateInstance(cn.nukkit.Server.class);
            java.lang.reflect.Field instance = cn.nukkit.Server.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, server);
            return "ok";
        });
        this.step("register drill", () -> { Registries.ENCHANTMENT.registerCustom(new Drill(), false); return "ok"; });

        Item pickaxe = this.step("netherite pickaxe", () -> Item.fromString("minecraft:netherite_pickaxe"));
        Item book = this.step("drill II book", () -> {
            Item b = Item.get(Item.ENCHANTED_BOOK);
            b.addEnchantment(Enchantment.get("ruppim:drill").setLevel(2));
            return b;
        });
        this.step("pickaxe isPickaxe", () -> pickaxe.isPickaxe());
        this.step("book id/nbt", () -> book.getId() + " " + book.getNamedTag());
        this.step("canEnchant", () -> Enchantment.get("ruppim:drill").canEnchant(pickaxe));
        this.step("compute pickaxe+book", () -> show(CustomAnvilRecipe.compute(pickaxe.clone(), book.clone())));
        this.step("explain pickaxe+book", () -> CustomAnvilRecipe.explain(pickaxe.clone(), book.clone()));
        this.step("compute book+pickaxe", () -> show(CustomAnvilRecipe.compute(book.clone(), pickaxe.clone())));

        // vanilla enchantment above the maximum
        Item helmet = this.step("netherite helmet", () -> Item.fromString("minecraft:netherite_helmet"));
        Item prot = this.step("protection V book", () -> {
            CustomBooks.register(Enchantment.ID_PROTECTION_ALL, new int[]{5}, Item::isArmor);
            Item b = Item.get(Item.ENCHANTED_BOOK);
            b.addEnchantment(Enchantment.get(Enchantment.ID_PROTECTION_ALL).setLevel(5, false));
            return b;
        });
        this.step("prot book nbt", () -> prot.getNamedTag());
        this.step("compute helmet+prot", () -> show(CustomAnvilRecipe.compute(helmet.clone(), prot.clone())));

        String all = String.join(" | ", this.report).replace('\n', ' ').replace('\r', ' ');
        List<DynamicTest> tests = new ArrayList<>();
        int n = 0;
        for (int i = 0; i < all.length(); i += 650) {
            String part = all.substring(i, Math.min(all.length(), i + 650));
            tests.add(DynamicTest.dynamicTest("R" + (++n) + " " + part, () -> Assertions.fail("diagnostic")));
        }
        return tests.stream();
    }
}
