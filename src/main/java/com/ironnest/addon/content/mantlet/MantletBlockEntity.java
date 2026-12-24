package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.content.CableAnchorRegistry;
import com.ironnest.addon.content.ModContent;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

/**
 * Data for the single-block gun mantlet. Only the two endpoint offsets, radius, colour and
 * owning Sable sub-level id are stored; the canvas is rebuilt each frame from the block's
 * current pose (no Verlet chains, collision or gravity).
 */
public class MantletBlockEntity extends BlockEntity {
    /** Default distance from the block to the turret (along -FACING) and to the barrel (+FACING). */
    public static final double DEFAULT_SPAN = 2.5;
    public static final double DEFAULT_RADIUS = 1.15;
    /** White keeps Create's cut limestone canvas texture at its true colours; dyes tint it. */
    public static final int DEFAULT_COLOR = 0xFFFFFF;
    public static final double MIN_SPAN = 0.5;
    public static final double MAX_SPAN = 8.0;

    private static final String TAG_SPAN = "MantletSpan";
    private static final String TAG_RADIUS = "MantletRadius";
    private static final String TAG_COLOR = "MantletColor";
    private static final String TAG_SUB_LEVEL = "MantletSubLevelId";

    private double turretOffset = DEFAULT_SPAN;
    private double barrelOffset = DEFAULT_SPAN;
    private double radius = DEFAULT_RADIUS;
    private int color = DEFAULT_COLOR;
    private UUID subLevelId;

    public MantletBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.MANTLET_BLOCK_BE.get(), pos, state);
        this.subLevelId = CableAnchorRegistry.subLevelIdAt(null, pos);
    }

    public double turretOffset() { return turretOffset; }
    public double barrelOffset() { return barrelOffset; }
    public double radius() { return radius; }
    public int color() { return color; }
    public UUID subLevelId() { return subLevelId; }

    public double span() { return turretOffset + barrelOffset; }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && subLevelId == null) {
            subLevelId = CableAnchorRegistry.subLevelIdAt(level, worldPosition);
        }
        MantletBlockRegistry.register(this);
    }

    @Override
    public void setRemoved() {
        MantletBlockRegistry.unregister(this);
        super.setRemoved();
    }

    /** Sneak + RMB rotates the barrel axis; normal RMB prints the current mount. */
    public InteractionResult onRightClick(Player player) {
        if (level == null || level.isClientSide) return InteractionResult.SUCCESS;
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS; // let dye/sponge paint first
        if (player.isShiftKeyDown()) {
            Direction current = getBlockState().getValue(MantletBlock.FACING);
            Direction next = Direction.from3DDataValue((current.get3DDataValue() + 1) % 6);
            level.setBlockAndUpdate(worldPosition, getBlockState().setValue(MantletBlock.FACING, next));
            sync();
            status(player, "chat.ironnest_addon.mantlet.axis", next.getName());
        } else {
            status(player, "chat.ironnest_addon.mantlet.status",
                    String.format(java.util.Locale.ROOT, "%.1f", span()),
                    String.format(java.util.Locale.ROOT, "%.2f", radius));
        }
        level.playSound(null, worldPosition, SoundEvents.UI_BUTTON_CLICK.value(),
                SoundSource.BLOCKS, 0.6F, 1.1F);
        return InteractionResult.SUCCESS;
    }

    /** Shift + mouse wheel changes the distance between the turret and barrel endpoints. */
    public void changeSpan(Player player, int direction) {
        if (level == null || level.isClientSide) return;
        double half = Mth.clamp(turretOffset + direction * 0.5, MIN_SPAN, MAX_SPAN);
        turretOffset = half;
        barrelOffset = half;
        sync();
        status(player, "chat.ironnest_addon.mantlet.span",
                String.format(java.util.Locale.ROOT, "%.1f", span()));
    }

    /** Dye / sponge recolours the canvas; -1 resets to the default charcoal. */
    public void setColor(Player player, int newColor) {
        if (level == null || level.isClientSide) return;
        color = newColor < 0 ? DEFAULT_COLOR : newColor;
        sync();
        status(player, "chat.ironnest_addon.mantlet.painted");
    }

    private void status(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(ChatFormatting.GRAY), true);
    }

    private void sync() {
        setChanged();
        if (level != null) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    private void writeData(CompoundTag tag) {
        tag.putDouble(TAG_SPAN, turretOffset);
        tag.putDouble(TAG_RADIUS, radius);
        tag.putInt(TAG_COLOR, color);
        if (subLevelId != null) tag.putUUID(TAG_SUB_LEVEL, subLevelId);
    }

    private void readData(CompoundTag tag) {
        turretOffset = tag.contains(TAG_SPAN)
                ? Mth.clamp(tag.getDouble(TAG_SPAN), MIN_SPAN, MAX_SPAN) : DEFAULT_SPAN;
        barrelOffset = turretOffset;
        radius = tag.contains(TAG_RADIUS) ? Mth.clamp(tag.getDouble(TAG_RADIUS), 0.3, 3.0) : DEFAULT_RADIUS;
        color = tag.contains(TAG_COLOR) ? tag.getInt(TAG_COLOR) : DEFAULT_COLOR;
        subLevelId = tag.hasUUID(TAG_SUB_LEVEL) ? tag.getUUID(TAG_SUB_LEVEL) : null;
        if (level != null) MantletBlockRegistry.register(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeData(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        readData(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        writeData(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
