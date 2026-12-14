package com.aeonpaths.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** 服务端可调规则（项目书 2.4：转锚开关、冷却等由服务器配置决定）。 */
public final class AeonConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ALLOW_PATH_TRANSFER;
    public static final ModConfigSpec.IntValue TRANSFER_COOLDOWN_HOURS;
    public static final ModConfigSpec.DoubleValue GAZE_GRAND_CHANCE;
    public static final ModConfigSpec.DoubleValue GAZE_DAY_CHANCE;
    public static final ModConfigSpec.DoubleValue GAZE_ABUNDANCE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue ECHO_CHANCE;
    public static final ModConfigSpec.BooleanValue TRIAL_ENABLED;
    public static final ModConfigSpec.IntValue TRIAL_PARTY_MAX_SIZE;
    public static final ModConfigSpec.BooleanValue TRIAL_CHECKPOINT_ENABLED;
    public static final ModConfigSpec.IntValue TRIAL_INSTANCE_CLEANUP_MINUTES;
    public static final ModConfigSpec.BooleanValue TRIAL_DEBUG_LOGGING;
    public static final ModConfigSpec.IntValue TRIAL_COMPLETION_RESONANCE;
    public static final ModConfigSpec.IntValue BEHAVIOR_RESONANCE_INTERVAL;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Paths of the Aeons - general").push("general");
        ALLOW_PATH_TRANSFER = builder
                .comment("Allow players to change their anchored path via the understanding & trial process.")
                .define("allowPathTransfer", true);
        TRANSFER_COOLDOWN_HOURS = builder
                .comment("Cooldown in hours after a successful path transfer before another transfer can start.")
                .defineInRange("transferCooldownHours", 1, 0, 720);
        builder.pop();
        builder.comment("Paths of the Aeons - aeon gaze (chapter 8: the gaze is extremely rare, never a farmable reward)").push("gaze");
        GAZE_GRAND_CHANCE = builder
                .comment("Chance that an eligible player (stage V, deep behavior record, grand world act done) receives the Aeon's gaze after another grand interference (>=512 blocks).")
                .defineInRange("gazeGrandChance", 0.05, 0.0, 1.0);
        GAZE_DAY_CHANCE = builder
                .comment("Chance per in-game day that an eligible player receives the gaze on their first path-aligned act of the day.")
                .defineInRange("gazeDayChance", 0.01, 0.0, 1.0);
        GAZE_ABUNDANCE_MULTIPLIER = builder
                .comment("Abundance favor: Yaoshi answers every call, so the Abundance path's gaze chances (grand and daily) are multiplied by this factor. Eligibility gates are unchanged.")
                .defineInRange("gazeAbundanceMultiplier", 3.0, 1.0, 100.0);
        ECHO_CHANCE = builder
                .comment("Chance for a minor path echo on a path-aligned act at stage III+ (throttled to at most one per 10 minutes).")
                .defineInRange("echoChance", 0.01, 0.0, 1.0);
        builder.pop();
        builder.comment("Paths of the Aeons - ascension trials (TRIAL-REWORK: multi-step path trials replacing behavior counts)").push("trial");
        TRIAL_ENABLED = builder
                .comment("Master switch for the reworked ascension trials. When off, stage gates have no trial requirement (the legacy behavior-count trials were removed in 1.6.0 and are never used).")
                .define("trialEnabled", true);
        TRIAL_PARTY_MAX_SIZE = builder
                .comment("Maximum party size for cooperative trials (1-4). Solo completion is always possible and cannot be disabled.")
                .defineInRange("trialPartyMaxSize", 4, 1, 4);
        TRIAL_CHECKPOINT_ENABLED = builder
                .comment("Step checkpoints: failing a step resets only that step. When off, failing restarts the whole trial.")
                .define("trialStepCheckpointEnabled", true);
        TRIAL_INSTANCE_CLEANUP_MINUTES = builder
                .comment("Minutes after which orphaned trial instances are cleaned up.")
                .defineInRange("trialInstanceCleanupMinutes", 15, 1, 60);
        TRIAL_DEBUG_LOGGING = builder
                .comment("Verbose trial progress logging (key completions/failures are always logged at info level).")
                .define("trialDebugLogging", false);
        TRIAL_COMPLETION_RESONANCE = builder
                .comment("Small resonance reward granted once when an ascension trial is completed (0-20). Promotion still requires the stage resonance threshold.")
                .defineInRange("trialCompletionResonanceReward", 10, 0, 20);
        BEHAVIOR_RESONANCE_INTERVAL = builder
                .comment("Practice conversion: every N signature path behaviors grant +1 resonance. One-time quest/trial resonance alone cannot reach the stage thresholds, so daily practice has to count.")
                .defineInRange("behaviorResonanceInterval", 2, 1, 100);
        builder.pop();
        SPEC = builder.build();
    }

    private AeonConfig() {
    }
}
