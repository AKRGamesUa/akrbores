package ua.akrgames.akrbores.config;

import org.bukkit.Material;
import java.util.List;
import java.util.Map;

public class BoreConfig {
    private final String id;
    private final Material boreBlock;
    private final Material markupBlock;
    private final int digSpeed;
    private final String headTexture;
    private final String headDisplayName;
    private final List<String> headLore;
    private final boolean breakBedrock;
    private final boolean breakBarrier;
    private final boolean breakCommandBlock;
    private final String guiTitle;
    private final int guiSize;
    private final Map<Integer, BoreGuiItem> guiItems;
    private final String drillTexture;
    private final double standHeightOffset;
    private final int digAreaX;
    private final int digAreaY;
    private final int digAreaZ;
    private final int markupSizeX;
    private final int markupSizeZ;
    private final String centerParticle;
    private final String standParticle;
    private final int particleDensity;
    private final float particleSpeed;
    private final String progressText;
    private final String blocksText;
    private final double progressHologramYOffset;
    private final double blocksHologramYOffset;
    private final int barrelSize;
    private final int particleCount;
    private final String barrelTitle;
    private final int maxDigY;
    private final String breakSound;
    private final org.bukkit.Sound resolvedBreakSound;
    private final org.bukkit.Particle resolvedCenterParticle;
    private final org.bukkit.Particle resolvedStandParticle;

    public BoreConfig(String id, Material boreBlock, Material markupBlock, int digSpeed, String headTexture, String headDisplayName, List<String> headLore, boolean breakBedrock, boolean breakBarrier, boolean breakCommandBlock, String guiTitle, int guiSize, Map<Integer, BoreGuiItem> guiItems, String drillTexture, double standHeightOffset, int digAreaX, int digAreaY, int digAreaZ, int markupSizeX, int markupSizeZ, String centerParticle, String standParticle, int particleDensity, float particleSpeed, String progressText, String blocksText, double progressHologramYOffset, double blocksHologramYOffset, int barrelSize, int particleCount, String barrelTitle, int maxDigY, String breakSound) {
        this.id = id;
        this.boreBlock = boreBlock;
        this.markupBlock = markupBlock;
        this.digSpeed = digSpeed;
        this.headTexture = headTexture;
        this.headDisplayName = headDisplayName;
        this.headLore = List.copyOf(headLore);
        this.breakBedrock = breakBedrock;
        this.breakBarrier = breakBarrier;
        this.breakCommandBlock = breakCommandBlock;
        this.guiTitle = guiTitle;
        this.guiSize = guiSize;
        this.guiItems = Map.copyOf(guiItems);
        this.drillTexture = drillTexture;
        this.standHeightOffset = standHeightOffset;
        this.digAreaX = digAreaX;
        this.digAreaY = digAreaY;
        this.digAreaZ = digAreaZ;
        this.markupSizeX = markupSizeX;
        this.markupSizeZ = markupSizeZ;
        this.centerParticle = centerParticle;
        this.standParticle = standParticle;
        this.particleDensity = particleDensity;
        this.particleSpeed = particleSpeed;
        this.progressText = progressText;
        this.blocksText = blocksText;
        this.progressHologramYOffset = progressHologramYOffset;
        this.blocksHologramYOffset = blocksHologramYOffset;
        this.barrelSize = barrelSize;
        this.particleCount = particleCount;
        this.barrelTitle = barrelTitle;
        this.maxDigY = maxDigY;
        this.breakSound = breakSound;
        this.resolvedBreakSound = resolveSound(breakSound);
        this.resolvedCenterParticle = resolveParticle(centerParticle);
        this.resolvedStandParticle = resolveParticle(standParticle);
    }

    private static org.bukkit.Sound resolveSound(String name) {
        try {
            return (org.bukkit.Sound) org.bukkit.Sound.class.getMethod("valueOf", String.class).invoke(null, name);
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            return null;
        }
    }

    private static org.bukkit.Particle resolveParticle(String name) {
        try {
            return org.bukkit.Particle.valueOf(name);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public org.bukkit.Sound getResolvedBreakSound() { return resolvedBreakSound; }
    public org.bukkit.Particle getResolvedCenterParticle() { return resolvedCenterParticle; }
    public org.bukkit.Particle getResolvedStandParticle() { return resolvedStandParticle; }

    public String getId() { return id; }
    public Material getBoreBlock() { return boreBlock; }
    public Material getMarkupBlock() { return markupBlock; }
    public int getDigSpeed() { return digSpeed; }
    public String getHeadTexture() { return headTexture; }
    public String getHeadDisplayName() { return headDisplayName; }
    public List<String> getHeadLore() { return headLore; }
    public boolean isBreakBedrock() { return breakBedrock; }
    public boolean isBreakBarrier() { return breakBarrier; }
    public boolean isBreakCommandBlock() { return breakCommandBlock; }
    public String getGuiTitle() { return guiTitle; }
    public int getGuiSize() { return guiSize; }
    public Map<Integer, BoreGuiItem> getGuiItems() { return guiItems; }
    public BoreGuiItem getGuiItem(Material material) {
        for (BoreGuiItem item : guiItems.values()) {
            if (item.getMaterial() == material) {
                return item;
            }
        }
        return null;
    }
    public String getDrillTexture() { return drillTexture; }
    public double getStandHeightOffset() { return standHeightOffset; }
    public int getDigAreaX() { return digAreaX; }
    public int getDigAreaY() { return digAreaY; }
    public int getDigAreaZ() { return digAreaZ; }
    public int getMarkupSizeX() { return markupSizeX; }
    public int getMarkupSizeZ() { return markupSizeZ; }
    public String getCenterParticle() { return centerParticle; }
    public String getStandParticle() { return standParticle; }
    public int getParticleDensity() { return particleDensity; }
    public float getParticleSpeed() { return particleSpeed; }
    public String getProgressText() { return progressText; }
    public String getBlocksText() { return blocksText; }
    public double getProgressHologramYOffset() { return progressHologramYOffset; }
    public double getBlocksHologramYOffset() { return blocksHologramYOffset; }
    public int getBarrelSize() { return barrelSize; }
    public int getParticleCount() { return particleCount; }
    public String getBarrelTitle() { return barrelTitle; }
    public int getMaxDigY() { return maxDigY; }
    public String getBreakSound() { return breakSound; }

}
