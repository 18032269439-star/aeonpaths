package com.aeonpaths.client;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.ability.PathAbility;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 权能按键绑定（客户端本地设置，不走游戏自带的控制页）。
 *
 * 为什么不用游戏控制页：控制页会列出全部已注册按键，无法按玩家当前命途过滤，
 * 其他命途的权能会全部堆在那里。本设置只在 mod 自己的「权能按键设置」页里出现，
 * 那里只列当前命途的权能（用户 2026-11-16 的要求）。
 *
 * 绑定按权能 id 独立保存在 config/aeonpaths_keybinds.json，
 * 换命途不会丢失任何命途已设好的键。后续新增权能自动适用同一套规则。
 */
public final class AbilityKeyBindings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, Integer>>() {
    }.getType();

    private static Map<String, Integer> bindings;

    private AbilityKeyBindings() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("aeonpaths_keybinds.json");
    }

    public static void load() {
        if (bindings != null) {
            return;
        }
        bindings = new HashMap<>();
        Path file = file();
        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file)) {
                Map<String, Integer> loaded = GSON.fromJson(reader, MAP_TYPE);
                if (loaded != null) {
                    bindings.putAll(loaded);
                }
            } catch (Exception e) {
                AeonPaths.LOGGER.warn("Failed to load ability key bindings, using defaults", e);
            }
        }
    }

    private static void save() {
        try (Writer writer = Files.newBufferedWriter(file())) {
            GSON.toJson(bindings, writer);
        } catch (Exception e) {
            AeonPaths.LOGGER.warn("Failed to save ability key bindings", e);
        }
    }

    /** 取某项权能的绑定键码；未设置过时用默认（第一项 G、第二项 H、其余不绑）。 */
    public static int getKey(PathAbility ability) {
        load();
        Integer stored = bindings.get(ability.id());
        return stored != null ? stored : defaultKey(ability);
    }

    public static void setKey(PathAbility ability, int keyCode) {
        load();
        bindings.put(ability.id(), keyCode);
        save();
    }

    // ---- 鼠标按键编码（1.11.0）：键盘用 GLFW 键码（非负），鼠标键存为 -(1000+按钮号） ----
    private static final int MOUSE_BASE = 1000;

    public static int encodeMouse(int button) {
        return -(MOUSE_BASE + button);
    }

    public static boolean isMouse(int code) {
        return code <= -MOUSE_BASE;
    }

    public static int mouseButton(int code) {
        return -code - MOUSE_BASE;
    }

    /** 任意 id 的绑定（特殊动作如轮盘呼出键也走同一份存档）。 */
    public static int getKeyById(String id, int defaultCode) {
        load();
        Integer stored = bindings.get(id);
        return stored != null ? stored : defaultCode;
    }

    public static void setKeyById(String id, int keyCode) {
        load();
        bindings.put(id, keyCode);
        save();
    }

    /** 权能轮盘呼出键的存档 id 与默认值（X）。 */
    public static final String WHEEL_ID = "aeonpaths:wheel";

    public static int wheelKey() {
        return getKeyById(WHEEL_ID, GLFW.GLFW_KEY_X);
    }

    /** 绑定码的显示名：键盘键名 / 鼠标键名 / 未绑定。 */
    public static Component displayName(int code) {
        if (code == GLFW.GLFW_KEY_UNKNOWN) {
            return Component.translatable("gui.aeonpaths.keys.unbound");
        }
        if (isMouse(code)) {
            return InputConstants.Type.MOUSE.getOrCreate(mouseButton(code)).getDisplayName();
        }
        return InputConstants.getKey(code, 0).getDisplayName();
    }

    private static int defaultKey(PathAbility ability) {
        List<PathAbility> actives = PathAbility.ofPath(ability.path()).stream()
                .filter(a -> !a.isPassive()).toList();
        int slot = actives.indexOf(ability);
        return slot == 0 ? GLFW.GLFW_KEY_G
                : slot == 1 ? GLFW.GLFW_KEY_H : GLFW.GLFW_KEY_UNKNOWN;
    }
}
