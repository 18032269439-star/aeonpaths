package com.aeonpaths.service;

import com.aeonpaths.config.AeonConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * TRIAL-REWORK 第 6 批：升阶试炼队伍（运行时状态，不持久化——服务器重启即解散）。
 * partyId 约定为队长 UUID 字符串；成员集合首位恒为队长。
 * 队伍本身只管成员关系；试炼的影子跟随与参与校验在 TrialService。
 */
public final class PartyService {

    private static final Map<String, LinkedHashSet<UUID>> PARTIES = new HashMap<>();
    private static final Map<UUID, String> INVITES = new HashMap<>();

    private PartyService() {
    }

    public static Set<UUID> members(String partyId) {
        return PARTIES.get(partyId);
    }

    public static String partyOf(UUID playerId) {
        for (Map.Entry<String, LinkedHashSet<UUID>> entry : PARTIES.entrySet()) {
            if (entry.getValue().contains(playerId)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static boolean isLeader(UUID playerId) {
        String partyId = partyOf(playerId);
        if (partyId == null) {
            return false;
        }
        Set<UUID> members = PARTIES.get(partyId);
        return members != null && !members.isEmpty()
                && members.iterator().next().equals(playerId);
    }

    /** 创建队伍（已在队伍中则返回现有队伍）。 */
    public static String create(ServerPlayer leader) {
        String existing = partyOf(leader.getUUID());
        if (existing != null) {
            return existing;
        }
        String partyId = leader.getUUID().toString();
        LinkedHashSet<UUID> members = new LinkedHashSet<>();
        members.add(leader.getUUID());
        PARTIES.put(partyId, members);
        return partyId;
    }

    /** 队长邀请：返回失败原因键，成功返回 null。 */
    public static String invite(ServerPlayer leader, ServerPlayer target) {
        String partyId = partyOf(leader.getUUID());
        if (partyId == null || !isLeader(leader.getUUID())) {
            return "message.aeonpaths.party_not_leader";
        }
        if (partyOf(target.getUUID()) != null) {
            return "message.aeonpaths.party_target_in_party";
        }
        Set<UUID> members = PARTIES.get(partyId);
        if (members.size() >= AeonConfig.TRIAL_PARTY_MAX_SIZE.get()) {
            return "message.aeonpaths.party_full";
        }
        INVITES.put(target.getUUID(), partyId);
        target.sendSystemMessage(Component.translatable("message.aeonpaths.party_invited",
                leader.getGameProfile().getName()));
        return null;
    }

    /** 接受邀请：返回失败原因键，成功返回 null。 */
    public static String accept(ServerPlayer player) {
        String partyId = INVITES.remove(player.getUUID());
        if (partyId == null) {
            return "message.aeonpaths.party_no_invite";
        }
        Set<UUID> members = PARTIES.get(partyId);
        if (members == null) {
            return "message.aeonpaths.party_no_invite";
        }
        if (partyOf(player.getUUID()) != null) {
            return "message.aeonpaths.party_target_in_party";
        }
        if (members.size() >= AeonConfig.TRIAL_PARTY_MAX_SIZE.get()) {
            return "message.aeonpaths.party_full";
        }
        members.add(player.getUUID());
        for (UUID memberId : members) {
            ServerPlayer member = player.getServer().getPlayerList().getPlayer(memberId);
            if (member != null && !memberId.equals(player.getUUID())) {
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.party_member_joined", player.getGameProfile().getName()));
            }
        }
        return null;
    }

    /** 离开队伍：队长离开 = 解散。离开后由 TrialService 处理影子试炼的收尾。 */
    public static void leave(ServerPlayer player) {
        String partyId = partyOf(player.getUUID());
        INVITES.remove(player.getUUID());
        if (partyId == null) {
            TrialService.onPartyLeave(player);
            return;
        }
        Set<UUID> members = PARTIES.get(partyId);
        boolean wasLeader = isLeader(player.getUUID());
        if (wasLeader) {
            PARTIES.remove(partyId);
            if (members != null) {
                for (UUID memberId : members) {
                    if (memberId.equals(player.getUUID())) {
                        continue;
                    }
                    ServerPlayer member = player.getServer().getPlayerList().getPlayer(memberId);
                    if (member != null) {
                        member.sendSystemMessage(Component.translatable(
                                "message.aeonpaths.party_disbanded"));
                        TrialService.onPartyLeave(member);
                    }
                }
            }
        } else if (members != null) {
            members.remove(player.getUUID());
            for (UUID memberId : members) {
                ServerPlayer member = player.getServer().getPlayerList().getPlayer(memberId);
                if (member != null) {
                    member.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.party_member_left", player.getGameProfile().getName()));
                }
            }
        }
        TrialService.onPartyLeave(player);
    }

    /** 玩家下线时清掉其待接受邀请（队伍成员关系保留到服务器重启）。 */
    public static void onLogout(ServerPlayer player) {
        INVITES.remove(player.getUUID());
    }
}
