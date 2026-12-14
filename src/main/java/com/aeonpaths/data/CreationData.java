package com.aeonpaths.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * V0.4 创造系统数据（独立附件，与命途档案、探索数据分开）：
 * 虚无容器与记忆造物存的物品（只存物品 id 与数量——虚无会磨平附魔与铭文，
 * 记忆造物重现的是物品的"形"；这是明确的设计取舍，见 V0.4 报告）、
 * 记忆容器的经验银行、已布下的装置、具现的临时伙伴。
 *
 * 装置编码为字符串 "kind;dimension;x;y;z;extra"：
 * kind ∈ trap（巡猎陷阱）/ charge（定向爆破）/ node（同谐节点）/
 * trick（戏法机关）/ device（计算设备）/ platform（虚无结构方块）；
 * extra 为到期 tick（charge/platform 用），其余为 0。
 * 伙伴编码为 "kind;uuid;expiryTick"：kind ∈ allay（忆灵）/ golem（演算机体）。
 * 猎犬是永久驯服宠物，单独存 uuid。
 */
public class CreationData {
    public String voidItemId = "";
    public int voidCount = 0;
    public String memItemId = "";
    public int memCount = 0;
    public int xpBank = 0;
    public List<String> devices = new ArrayList<>();
    public List<String> companions = new ArrayList<>();
    public String houndUuid = "";
    public long lastDeviceTick = 0;

    public static final Codec<CreationData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("void_item", "").forGetter(d -> d.voidItemId),
            Codec.INT.optionalFieldOf("void_count", 0).forGetter(d -> d.voidCount),
            Codec.STRING.optionalFieldOf("mem_item", "").forGetter(d -> d.memItemId),
            Codec.INT.optionalFieldOf("mem_count", 0).forGetter(d -> d.memCount),
            Codec.INT.optionalFieldOf("xp_bank", 0).forGetter(d -> d.xpBank),
            Codec.STRING.listOf().optionalFieldOf("devices", List.of()).forGetter(d -> d.devices),
            Codec.STRING.listOf().optionalFieldOf("companions", List.of()).forGetter(d -> d.companions),
            Codec.STRING.optionalFieldOf("hound", "").forGetter(d -> d.houndUuid),
            Codec.LONG.optionalFieldOf("last_device_tick", 0L).forGetter(d -> d.lastDeviceTick)
    ).apply(instance, (voidItem, voidCount, memItem, memCount, xpBank, devices, companions, hound, lastTick) -> {
        CreationData data = new CreationData();
        data.voidItemId = voidItem;
        data.voidCount = voidCount;
        data.memItemId = memItem;
        data.memCount = memCount;
        data.xpBank = xpBank;
        data.devices = new ArrayList<>(devices);
        data.companions = new ArrayList<>(companions);
        data.houndUuid = hound;
        data.lastDeviceTick = lastTick;
        return data;
    }));

    public long countDevices(String kind) {
        return devices.stream().filter(s -> s.startsWith(kind + ";")).count();
    }
}
