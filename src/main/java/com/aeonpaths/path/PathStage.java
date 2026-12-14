package com.aeonpaths.path;

/**
 * 共鸣五阶段。阈值、负荷上限、单次方块处理预算均按项目书第五、六、十章。
 */
public enum PathStage {
    I(1, 0, 100, 16),
    II(2, 100, 120, 64),
    III(3, 300, 150, 256),
    IV(4, 550, 180, 1024),
    V(5, 800, 220, 4096);

    private final int index;
    private final int minDepth;
    private final int loadCap;
    private final int blockBudget;

    PathStage(int index, int minDepth, int loadCap, int blockBudget) {
        this.index = index;
        this.minDepth = minDepth;
        this.loadCap = loadCap;
        this.blockBudget = blockBudget;
    }

    public int index() {
        return index;
    }

    public int minDepth() {
        return minDepth;
    }

    /** 基础权能负荷上限（项目书第六章） */
    public int loadCap() {
        return loadCap;
    }

    /** 单次世界干涉方块处理预算（项目书第十章） */
    public int blockBudget() {
        return blockBudget;
    }

    public String nameKey() {
        return "stage.aeonpaths." + index;
    }

    public static PathStage fromResonance(int resonance) {
        PathStage result = I;
        for (PathStage stage : values()) {
            if (resonance >= stage.minDepth) {
                result = stage;
            }
        }
        return result;
    }

    public static PathStage byIndex(int index) {
        for (PathStage stage : values()) {
            if (stage.index == index) {
                return stage;
            }
        }
        return I;
    }
}
