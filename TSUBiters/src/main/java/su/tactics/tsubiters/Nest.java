package su.tactics.tsubiters;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;

/** One saved living entity; the flesh volumes are vanilla-style, unsaved multipart targets. */
public final class Nest extends LivingEntity {
    public static final float MODEL_SCALE = 3.0F;
    // Relative to the center of the placement cell at floor height. Includes breathing.
    static final AABB ENVELOPE = new AABB(-4.91, 0, -4.54, 4.91, 4.01, 4.54);
    // Fitted to the lower organ, two shoulder axes, upper membrane and crown respectively.
    // The thin root mat and the outer fingers do not take damage or block movement.
    private static final List<AABB> FLESH = List.of(
            new AABB(-2.70, .29, -2.27, 2.70, 1.53, 2.27),
            new AABB(-3.02, .92, -1.65, 2.92, 2.15, 1.85),
            new AABB(-1.78, .96, -2.84, 1.76, 2.22, 2.88),
            new AABB(-2.34, 1.32, -2.11, 2.24, 2.65, 2.12),
            new AABB(-1.48, 2.40, -1.29, .57, 3.20, 1.11),
            new AABB(-1.10, 3.08, -.74, -.12, 3.84, .35));
    private final FleshPart[] parts;
    private final boolean spitter;

    Nest(EntityType<? extends Nest> type, Level level, boolean spitter) {
        super(type, level);
        this.spitter = spitter;
        blocksBuilding = false;
        setNoGravity(true);
        parts = FLESH.stream().map(box -> new FleshPart(this, box)).toArray(FleshPart[]::new);
        // Reserve a contiguous range the same way the dragon does. The add-entity packet
        // supplies the base ID and setId remaps these same children on the client.
        setId(ENTITY_COUNTER.getAndAdd(parts.length + 1) + 1);
        syncParts();
    }

    static AttributeSupplier.Builder attributes() {
        return createLivingAttributes().add(Attributes.MAX_HEALTH, 60).add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    public boolean isSpitter() { return spitter; }
    @Override public boolean isMultipartEntity() { return true; }
    @Override public PartEntity<?>[] getParts() { return parts; }

    @Override public void setId(int id) {
        super.setId(id);
        if (parts != null) for (int i = 0; i < parts.length; i++) parts[i].setId(id + i + 1);
    }

    @Override public void setPos(double x, double y, double z) {
        super.setPos(x, y, z);
        if (parts != null) syncParts();
    }

    private void syncParts() {
        for (FleshPart part : parts) {
            AABB box = part.shape.move(position());
            Vec3 center = box.getCenter();
            part.setPos(center.x, box.minY, center.z);
            part.setBoundingBox(box);
            part.setOldPosAndRot();
        }
    }

    @Override public void tick() {
        super.tick();
        if (isAlive() && level() instanceof ServerLevel server) NestSpawning.tick(server, this);
        if (level().isClientSide && !isAlive()) disableBuildingCollision();
    }

    @Override public void die(DamageSource source) {
        super.die(source);
        if (!isAlive()) disableBuildingCollision();
    }

    private void disableBuildingCollision() {
        for (FleshPart part : parts) part.blocksBuilding = false;
    }

    @Override public void move(MoverType type, Vec3 motion) {}
    @Override public void push(double x, double y, double z) {}
    @Override public boolean isPushable() { return false; }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean startRiding(Entity vehicle, boolean force) { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.BLOCK; }

    @Override public AABB getBoundingBoxForCulling() { return ENVELOPE.move(position()); }
    @Override public boolean shouldRenderAtSqrDistance(double distance) { return distance < 80 * 80; }
    @Override public SoundSource getSoundSource() { return SoundSource.HOSTILE; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.SLIME_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.SLIME_DEATH; }
    @Override public Iterable<ItemStack> getArmorSlots() { return List.of(); }
    @Override public ItemStack getItemBySlot(EquipmentSlot slot) { return ItemStack.EMPTY; }
    @Override public void setItemSlot(EquipmentSlot slot, ItemStack stack) {}
    @Override public HumanoidArm getMainArm() { return HumanoidArm.RIGHT; }
    @Override public ItemStack getPickResult() { return new ItemStack(TSUBiters.nestItem(spitter)); }

    // Player sweep also queries LivingEntities (including the anchor). Only the real
    // multipart target may apply player melee damage; no extra damage via the anchor.
    @Override public boolean hurt(DamageSource source, float amount) {
        return !(source.getDirectEntity() instanceof Player) && super.hurt(source, amount);
    }

    private boolean hurtPart(FleshPart part, DamageSource source, float amount) {
        if (level().isClientSide || !isAlive()) return false;
        if (source.getDirectEntity() instanceof Player player) {
            Vec3 eye = player.getEyePosition();
            AABB target = part.getBoundingBox().inflate(part.getPickRadius());
            // Client picking uses the same flesh boxes. Check the unobstructed ray on
            // the server as well, allowing the vanilla packet's small reach margin.
            Vec3 hit = target.contains(eye) ? eye : target.clip(eye,
                    eye.add(player.getLookAngle().scale(player.entityInteractionRange() + 1))).orElse(null);
            if (hit == null || !clearRay(eye, hit, player)) return false;
        } else if (source.getDirectEntity() instanceof AbstractArrow arrow) {
            // Vanilla arrow picking inflates target boxes by .3. If this detects the
            // fringe beside a wall, the actual surface still must be reachable.
            Vec3 at = arrow.position();
            AABB box = part.getBoundingBox();
            Vec3 near = new Vec3(Mth.clamp(at.x, box.minX, box.maxX),
                    Mth.clamp(at.y, box.minY, box.maxY), Mth.clamp(at.z, box.minZ, box.maxZ));
            Vec3 hit = box.clip(at, at.add(arrow.getDeltaMovement())).orElse(near);
            if (!clearRay(at, hit, arrow)) return false;
            if (arrow.getPierceLevel() > 0) {
                // A piercing arrow sees individual runtime part IDs. Spend damage on
                // this nest only once, even when it enters a second overlapping part.
                String key = "tsubiters:nest_hit/" + getUUID();
                if (arrow.getPersistentData().getBoolean(key)) return true;
                arrow.getPersistentData().putBoolean(key, true);
            }
        } else if (source.getDirectEntity() == null || !source.is(DamageTypeTags.IS_PROJECTILE)) {
            return false; // environmental/explosion damage is handled by the anchor
        }
        return super.hurt(source, amount);
    }

    private boolean clearRay(Vec3 from, Vec3 to, Entity actor) {
        return from.equals(to) || level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor)).getType() == HitResult.Type.MISS;
    }

    private static final class FleshPart extends PartEntity<Nest> {
        private final AABB shape;

        private FleshPart(Nest nest, AABB shape) {
            super(nest);
            this.shape = shape;
            blocksBuilding = true;
        }

        @Override public boolean isAlive() { return getParent().isAlive(); }
        @Override public boolean isPickable() { return isAlive(); }
        @Override public boolean canBeCollidedWith() { return isAlive(); }
        @Override public boolean is(Entity other) { return this == other || getParent() == other; }
        @Override public ItemStack getPickResult() { return getParent().getPickResult(); }
        @Override public boolean shouldBeSaved() { return false; }
        @Override public boolean hurt(DamageSource source, float amount) { return getParent().hurtPart(this, source, amount); }
        @Override protected void defineSynchedData(SynchedEntityData.Builder data) {}
        @Override protected void readAdditionalSaveData(CompoundTag tag) {}
        @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    }
}
