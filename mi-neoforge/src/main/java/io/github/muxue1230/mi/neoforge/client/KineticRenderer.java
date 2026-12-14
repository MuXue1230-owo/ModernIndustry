package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.anim.Spin;
import io.github.muxue1230.mi.machines.anim.Spinning;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 通用的动画部件渲染器：方块模型只画静止的部分，会动的部件做成独立模型，由这里按转速转动或往复。
 * 部件模型和方块模型同一朝向（正面朝北），先按方块状态转到实际朝向，再做部件自己的运动。
 * 渲染细节「最简」时部件停在初始位置。
 */
public final class KineticRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
    /** 部件怎么动。 */
    public enum Motion {
        /** 绕轴转，角度 = 相位 × ratio。 */
        ROTATE,
        /** 沿轴来回（活塞、连杆）：位移 = amp × (1 − cos(相位 × ratio)) / 2。 */
        SLIDE,
        /** 锤：慢慢提起、快速落下（每圈前 75% 提起，后 25% 落下）。 */
        HAMMER,
        /** 曲柄销：在垂直于轴的平面里绕 pivot 公转（自身不转），amp 是曲柄半径（像素）。 */
        ORBIT
    }

    public record Part(ModelResourceLocation model, Vector3f pivot, Vector3f axis, Motion motion, float ratio, float amp, float phase, int group,
                       Vector3f offset) {
        public Part(ModelResourceLocation model, Vector3f pivot, Vector3f axis, Motion motion, float ratio, float amp, float phase) {
            this(model, pivot, axis, motion, ratio, amp, phase, 0, new Vector3f());
        }

        /** 归到第 g 组转速（见 {@link Spinning#animRpm(int)}）。 */
        public Part group(int g) {
            return new Part(model, pivot, axis, motion, ratio, amp, phase, g, offset);
        }

        /** 加一个相位偏移（度）。 */
        public Part shift(float degrees) {
            return new Part(model, pivot, axis, motion, ratio, amp, phase + degrees, group, offset);
        }

        /** 整个部件先平移（像素，模型坐标）：模型坐标只能在 −16..32 之内，伸到更远的部件（蒸汽机后面的飞轮）这样摆过去。 */
        public Part at(float x, float y, float z) {
            return new Part(model, pivot, axis, motion, ratio, amp, phase, group, new Vector3f(x, y, z));
        }

        public static Part rotate(ModelResourceLocation m, float px, float py, float pz, Direction.Axis a, float ratio) {
            return new Part(m, new Vector3f(px, py, pz), unit(a), Motion.ROTATE, ratio, 0, 0);
        }

        public static Part slide(ModelResourceLocation m, Direction.Axis a, float ratio, float amp, float phase) {
            return new Part(m, new Vector3f(8, 8, 8), unit(a), Motion.SLIDE, ratio, amp, phase);
        }

        public static Part orbit(ModelResourceLocation m, Direction.Axis a, float ratio, float amp, float phase) {
            return new Part(m, new Vector3f(8, 8, 8), unit(a), Motion.ORBIT, ratio, amp, phase);
        }

        public static Part hammer(ModelResourceLocation m, float amp) {
            return new Part(m, new Vector3f(8, 8, 8), new Vector3f(0, 1, 0), Motion.HAMMER, 1, amp, 0);
        }

        private static Vector3f unit(Direction.Axis a) {
            return switch (a) {
                case X -> new Vector3f(1, 0, 0);
                case Y -> new Vector3f(0, 1, 0);
                case Z -> new Vector3f(0, 0, 1);
            };
        }
    }

    private final float maxDegPerTick;
    private final List<Part> parts;
    private final RenderType type;
    private final double reach;
    private final int groups;
    private final int lightBehind;

    private KineticRenderer(float maxDegPerTick, List<Part> parts, RenderType type, double reach, int lightBehind) {
        this.maxDegPerTick = maxDegPerTick;
        this.parts = parts;
        this.type = type;
        this.reach = reach;
        this.lightBehind = lightBehind;
        this.groups = parts.stream().mapToInt(Part::group).max().orElse(0) + 1;
    }

    public static <T extends BlockEntity> Builder<T> builder() {
        return new Builder<>();
    }

    public static ModelResourceLocation model(String path) {
        return ModelResourceLocation.standalone(MiConstants.id("block/" + path));
    }

    /** 所有渲染器用到的部件模型，要在 ModelEvent.RegisterAdditional 里登记。 */
    public static final List<ModelResourceLocation> MODELS = new ArrayList<>();

    public static final class Builder<T extends BlockEntity> {
        private float cap = 22.5f;
        private final List<Part> parts = new ArrayList<>();
        private RenderType type = RenderType.cutout();
        private double reach = 0;
        private int lightBehind = 0;

        private Builder() {
        }

        /** 每 tick 最多转几度（N 重对称的部件取 180/N 以下，否则看着像倒转）。 */
        public Builder<T> cap(float degPerTick) {
            cap = degPerTick;
            return this;
        }

        public Builder<T> part(Part p) {
            parts.add(p);
            if (!MODELS.contains(p.model())) MODELS.add(p.model());
            return this;
        }

        public Builder<T> parts(Consumer<Builder<T>> add) {
            add.accept(this);
            return this;
        }

        public Builder<T> type(RenderType t) {
            type = t;
            return this;
        }

        /** 部件伸出方块外的格数（大水车、蒸汽机飞轮），扩大视锥剔除用的包围盒。 */
        public Builder<T> reach(double blocks) {
            reach = blocks;
            return this;
        }

        /**
         * 部件画在方块后面第 n 格（多方块控制器：控制器本身不透光，按它自己的位置取亮度部件会是黑的），
         * 亮度改取那一格的。
         */
        public Builder<T> lightBehind(int n) {
            lightBehind = n;
            return this;
        }

        public KineticRenderer<T> build() {
            return new KineticRenderer<>(cap, List.copyOf(parts), type, reach, lightBehind);
        }
    }

    @Override
    public void render(T be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        draw(be, (Spinning) be, partial, pose, buffers, light);
    }

    /** 方块实体自己不带转速（多方块控制器、模块）时，由调用方给一个 {@link Spinning}。 */
    public void draw(BlockEntity be, Spinning anim, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (be.getLevel() == null) return;
        if (lightBehind > 0 && be.getBlockState().hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            light = net.minecraft.client.renderer.LevelRenderer.getLightColor(be.getLevel(),
                    be.getBlockPos().relative(be.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite(), lightBehind));
        }
        long time = be.getLevel().getGameTime();
        boolean animate = io.github.muxue1230.mi.core.config.MiClientConfig.animations();
        float[] phases = new float[groups];
        for (int g = 0; g < groups; g++) {
            Spin spin = anim.spin(g);
            spin.set(time, animate ? anim.animRpm(g) : 0, maxDegPerTick);
            phases[g] = animate ? spin.angle(time, partial) : 0;
        }
        BlockState state = be.getBlockState();
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        orient(pose, state);
        pose.translate(-0.5, -0.5, -0.5);
        for (Part p : parts) {
            pose.pushPose();
            if (p.offset().lengthSquared() > 0) pose.translate(p.offset().x / 16f, p.offset().y / 16f, p.offset().z / 16f);
            move(pose, p, phases[p.group()]);
            BakedModel model = Minecraft.getInstance().getModelManager().getModel(p.model());
            Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(type),
                    state, model, 1, 1, 1, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void move(PoseStack pose, Part p, float phase) {
        float a = (phase * p.ratio() + p.phase()) % 360f;
        switch (p.motion()) {
            case ROTATE -> {
                pose.translate(p.pivot().x / 16f, p.pivot().y / 16f, p.pivot().z / 16f);
                pose.mulPose(Axis.of(p.axis()).rotationDegrees(a));
                pose.translate(-p.pivot().x / 16f, -p.pivot().y / 16f, -p.pivot().z / 16f);
            }
            case SLIDE -> {
                float d = p.amp() * (1 - (float) Math.cos(Math.toRadians(a))) / 2f / 16f;
                pose.translate(p.axis().x * d, p.axis().y * d, p.axis().z * d);
            }
            case HAMMER -> {
                float t = a / 360f;
                float lift = t < 0.75f ? t / 0.75f : 1 - (t - 0.75f) / 0.25f;
                // 提起时先快后慢，落下是加速的
                float h = t < 0.75f ? (float) Math.sin(lift * Math.PI / 2) : lift * lift;
                float d = p.amp() * h / 16f;
                pose.translate(p.axis().x * d, p.axis().y * d, p.axis().z * d);
            }
            case ORBIT -> {
                // 和 ROTATE 同向：角度为 0 时在 pivot 正上方（轴为 Y 时在北边）
                double r = Math.toRadians(a);
                float s = (float) Math.sin(r) * p.amp() / 16f, c = (float) Math.cos(r) * p.amp() / 16f;
                Vector3f ax = p.axis();
                if (ax.x != 0) pose.translate(0, c, s * ax.x);
                else if (ax.y != 0) pose.translate(-s * ax.y, 0, -c);
                else pose.translate(-s * ax.z, c, 0);
            }
        }
    }

    private static void orient(PoseStack pose, BlockState state) {
        // 方块状态旋转：先绕 X 转 x 度，再绕 Y 转 y 度（都是顺时针，所以取负）
        int x = 0, y = 0;
        if (state.hasProperty(BlockStateProperties.FACING)) {
            Direction f = state.getValue(BlockStateProperties.FACING);
            switch (f) {
                case EAST -> y = 90;
                case SOUTH -> y = 180;
                case WEST -> y = 270;
                case UP -> x = 270;
                case DOWN -> x = 90;
                default -> { }
            }
        } else if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            y = (int) state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot() - 180;
            if (y < 0) y += 360;
        } else if (state.hasProperty(BlockStateProperties.AXIS)) {
            switch (state.getValue(BlockStateProperties.AXIS)) {
                case X -> { x = 90; y = 90; }
                case Z -> x = 90;
                default -> { }
            }
        } else if (state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
            // 水平轴方块（飞轮）的模型按轴沿 x 画
            if (state.getValue(BlockStateProperties.HORIZONTAL_AXIS) == Direction.Axis.Z) y = 90;
        }
        if (y != 0) pose.mulPose(Axis.YP.rotationDegrees(-y));
        if (x != 0) pose.mulPose(Axis.XP.rotationDegrees(-x));
    }

    @Override
    public AABB getRenderBoundingBox(T be) {
        return box(be);
    }

    public AABB box(BlockEntity be) {
        AABB box = new AABB(be.getBlockPos());
        return reach > 0 ? box.inflate(reach) : box;
    }

    @Override
    public boolean shouldRenderOffScreen(T be) {
        return reach > 0;
    }

    public boolean offScreen() {
        return reach > 0;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
