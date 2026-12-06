package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.module.Module;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** In-memory regression checks for the production AutoHoleFill classifier. */
public final class DefensiveModulesIntegrationCheck {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Fixture fixture = new Fixture();
        AutoHoleFill classifier = (AutoHoleFill) unsafe().allocateInstance(AutoHoleFill.class);
        Method isHole = AutoHoleFill.class.getDeclaredMethod("isHole", BlockPos.class);
        isHole.setAccessible(true);

        BlockPos single = new BlockPos(0, 64, 0);
        fixture.makeSingleHole(single, Blocks.BEDROCK);
        check((boolean) isHole.invoke(classifier, single), "a bedrock single hole is fillable");

        fixture.world.blocks.put(single.down(), Blocks.STONE.getDefaultState());
        check(!(boolean) isHole.invoke(classifier, single), "ordinary floor blocks are not blast-resistant hole floors");
        fixture.makeSingleHole(single, Blocks.OBSIDIAN);
        fixture.world.blocks.put(single.north(), Blocks.STONE.getDefaultState());
        check(!(boolean) isHole.invoke(classifier, single), "ordinary solid walls do not count as safe hole boundaries");
        fixture.makeSingleHole(single, Blocks.BEDROCK);
        fixture.world.blocks.put(single.up(2), Blocks.STONE.getDefaultState());
        check(!(boolean) isHole.invoke(classifier, single), "blocked headroom rejects an otherwise safe hole");

        BlockPos first = new BlockPos(5, 64, 5);
        fixture.makeDoubleHole(first, net.minecraft.util.Direction.EAST);
        check((boolean) isHole.invoke(classifier, first), "a sealed two-cell blast-resistant hole is recognized");
        fixture.world.blocks.put(first.offset(net.minecraft.util.Direction.EAST, 2), Blocks.STONE.getDefaultState());
        check(!(boolean) isHole.invoke(classifier, first), "an ordinary outer wall invalidates a double hole");

        fixture.world.loaded = false;
        check(!(boolean) isHole.invoke(classifier, single), "unloaded hole cells are never treated as fill candidates");
        System.out.println("DefensiveModulesIntegrationCheck: " + assertions + " assertions passed");
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class Fixture {
        final TestWorld world;

        Fixture() throws Exception {
            Minecraft minecraft = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            world = (TestWorld) unsafe().allocateInstance(TestWorld.class);
            world.blocks = new HashMap<>();
            world.loaded = true;
            world.border = new WorldBorder();
            minecraft.world = world;
            Module.mc = minecraft;
        }

        void makeSingleHole(BlockPos pos, net.minecraft.block.Block boundary) {
            world.blocks.clear();
            world.blocks.put(pos.down(), boundary.getDefaultState());
            for (net.minecraft.util.Direction direction : net.minecraft.util.Direction.Plane.HORIZONTAL) {
                world.blocks.put(pos.offset(direction), boundary.getDefaultState());
            }
        }

        void makeDoubleHole(BlockPos first, net.minecraft.util.Direction opening) {
            world.blocks.clear();
            BlockPos second = first.offset(opening);
            world.blocks.put(first.down(), Blocks.BEDROCK.getDefaultState());
            world.blocks.put(second.down(), Blocks.OBSIDIAN.getDefaultState());
            for (net.minecraft.util.Direction direction : net.minecraft.util.Direction.Plane.HORIZONTAL) {
                if (direction != opening) world.blocks.put(first.offset(direction), Blocks.BEDROCK.getDefaultState());
                if (direction != opening.getOpposite()) world.blocks.put(second.offset(direction), Blocks.BEDROCK.getDefaultState());
            }
        }
    }

    private static final class TestWorld extends ClientWorld {
        Map<BlockPos, BlockState> blocks;
        WorldBorder border;
        boolean loaded;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0L); }
        @Override public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }
        @Override public boolean isBlockLoaded(BlockPos pos) { return loaded; }
        @Override public WorldBorder getWorldBorder() { return border; }
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void set(Class<?> owner, Object instance, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }
}
