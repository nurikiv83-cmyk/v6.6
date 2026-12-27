package com.itzbroxxz.autobrewer;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Dual-mode smart navigator:
 * - Uses official Baritone API automatically via reflection if Baritone is installed.
 * - Otherwise runs a built-in 3D A* pathfinder with wall avoidance, 1-block step-ups,
 *   safe drops, hazard avoidance (lava/fire/cactus/magma), door opening, and stuck re-planning.
 */
public class BaseNavigator {
	private static final double ARRIVAL_DISTANCE_SQ = 3.8 * 3.8;
	private static final double WAYPOINT_REACH_SQ = 0.85 * 0.85;
	private static final int MAX_WALK_TICKS = 400; // 20s timeout
	private static final int MAX_ASTAR_NODES = 600;

	private static final int[][] CARDINAL_DIRS = {
			{1, 0}, {-1, 0}, {0, 1}, {0, -1}
	};

	private final boolean baritonePresent;
	private BlockPos targetPos = null;
	private int walkTicks = 0;
	private int stuckTicks = 0;
	private int replans = 0;
	private Vec3d lastPos = null;
	private boolean usingBaritone = false;
	private List<BlockPos> path = new ArrayList<>();
	private int pathIndex = 0;
	private int doorCooldown = 0;

	public BaseNavigator() {
		this.baritonePresent = FabricLoader.getInstance().isModLoaded("baritone");
	}

	public boolean isBaritoneAvailable() {
		return baritonePresent;
	}

	public boolean isNavigating() {
		return targetPos != null;
	}

	public BlockPos getTargetPos() {
		return targetPos;
	}

	public int getRemainingWaypoints() {
		return Math.max(0, path.size() - pathIndex);
	}

	public void navigateTo(MinecraftClient client, BlockPos pos, boolean preferBaritone) {
		this.targetPos = pos;
		this.walkTicks = 0;
		this.stuckTicks = 0;
		this.replans = 0;
		this.lastPos = client.player != null ? client.player.getEntityPos() : null;
		this.usingBaritone = false;
		this.path.clear();
		this.pathIndex = 0;

		if (preferBaritone && baritonePresent && triggerBaritoneGoto(pos)) {
			this.usingBaritone = true;
			return;
		}

		if (client.player != null && client.world != null) {
			computePath(client.world, client.player.getBlockPos(), pos);
		}
	}

	public void stop(MinecraftClient client) {
		if (usingBaritone && baritonePresent) {
			cancelBaritone();
		}
		if (client != null && client.options != null) {
			client.options.forwardKey.setPressed(false);
			client.options.jumpKey.setPressed(false);
			client.options.sprintKey.setPressed(false);
		}
		targetPos = null;
		walkTicks = 0;
		stuckTicks = 0;
		replans = 0;
		lastPos = null;
		usingBaritone = false;
		path.clear();
		pathIndex = 0;
	}

	public boolean tick(MinecraftClient client) {
		if (targetPos == null || client.player == null || client.world == null) {
			return true;
		}

		ClientPlayerEntity player = client.player;
		Vec3d goalCenter = Vec3d.ofCenter(targetPos);
		if (player.squaredDistanceTo(goalCenter) <= ARRIVAL_DISTANCE_SQ) {
			stop(client);
			return true;
		}

		walkTicks++;
		if (walkTicks > MAX_WALK_TICKS) {
			stop(client);
			return true;
		}

		if (usingBaritone) {
			return false;
		}

		if (doorCooldown > 0) {
			doorCooldown--;
		}

		// Stuck detection & automatic A* re-planning
		Vec3d currentPos = player.getEntityPos();
		if (lastPos != null && currentPos.squaredDistanceTo(lastPos) < 0.002) {
			stuckTicks++;
			if (stuckTicks > 25) {
				stuckTicks = 0;
				if (replans < 3) {
					replans++;
					computePath(client.world, player.getBlockPos(), targetPos);
				} else {
					stop(client);
					return true;
				}
			}
		} else {
			stuckTicks = 0;
		}
		lastPos = currentPos;

		// Choose active waypoint
		Vec3d steerTarget;
		if (!path.isEmpty() && pathIndex < path.size()) {
			BlockPos wp = path.get(pathIndex);
			Vec3d wpCenter = new Vec3d(wp.getX() + 0.5, wp.getY(), wp.getZ() + 0.5);
			double distSq = (player.getX() - wpCenter.x) * (player.getX() - wpCenter.x)
					+ (player.getZ() - wpCenter.z) * (player.getZ() - wpCenter.z);
			if (distSq <= WAYPOINT_REACH_SQ) {
				pathIndex++;
				if (pathIndex >= path.size()) {
					steerTarget = goalCenter;
				} else {
					BlockPos nextWp = path.get(pathIndex);
					steerTarget = new Vec3d(nextWp.getX() + 0.5, nextWp.getY(), nextWp.getZ() + 0.5);
				}
			} else {
				steerTarget = wpCenter;
			}
		} else {
			steerTarget = goalCenter;
		}

		// Open wooden doors or fence gates blocking the next step
		if (doorCooldown == 0 && client.interactionManager != null) {
			BlockPos ahead = BlockPos.ofFloored(steerTarget);
			BlockState aheadState = client.world.getBlockState(ahead);
			if ((aheadState.getBlock() instanceof DoorBlock && !aheadState.get(DoorBlock.OPEN))
					|| (aheadState.getBlock() instanceof FenceGateBlock && !aheadState.get(FenceGateBlock.OPEN))) {
				if (player.squaredDistanceTo(Vec3d.ofCenter(ahead)) <= 3.5 * 3.5) {
					client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
							new BlockHitResult(Vec3d.ofCenter(ahead), Direction.UP, ahead, false));
					doorCooldown = 12;
				}
			}
		}

		// Smooth yaw steering toward waypoint
		double dx = steerTarget.x - player.getX();
		double dz = steerTarget.z - player.getZ();
		float desiredYaw = (float) (MathHelper.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
		float deltaYaw = MathHelper.wrapDegrees(desiredYaw - player.getYaw());
		player.setYaw(player.getYaw() + MathHelper.clamp(deltaYaw, -25.0f, 25.0f));

		client.options.forwardKey.setPressed(true);
		client.options.sprintKey.setPressed(player.squaredDistanceTo(goalCenter) > 25.0 && Math.abs(deltaYaw) < 25.0f);

		boolean needJumpUp = steerTarget.y > player.getY() + 0.55;
		boolean shouldJump = (needJumpUp || player.horizontalCollision) && player.isOnGround();
		client.options.jumpKey.setPressed(shouldJump);
		return false;
	}

	private void computePath(World world, BlockPos start, BlockPos goal) {
		path.clear();
		pathIndex = 0;

		PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
		Map<BlockPos, Double> gScores = new HashMap<>();
		Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
		Set<BlockPos> closed = new HashSet<>();

		Node startNode = new Node(start, 0.0, heuristic(start, goal));
		open.add(startNode);
		gScores.put(start, 0.0);

		BlockPos bestClosest = start;
		double bestHeuristic = heuristic(start, goal);
		int explored = 0;

		while (!open.isEmpty() && explored < MAX_ASTAR_NODES) {
			Node current = open.poll();
			if (closed.contains(current.pos)) continue;
			closed.add(current.pos);
			explored++;

			double hNow = heuristic(current.pos, goal);
			if (hNow < bestHeuristic) {
				bestHeuristic = hNow;
				bestClosest = current.pos;
			}

			if (current.pos.getSquaredDistance(goal) <= 9.0) {
				bestClosest = current.pos;
				break;
			}

			for (int[] d : CARDINAL_DIRS) {
				for (int dy = 1; dy >= -3; dy--) {
					BlockPos next = current.pos.add(d[0], dy, d[1]);
					if (closed.contains(next)) continue;
					if (!isStandable(world, next)) continue;
					if (dy == 1 && !isPassable(world, current.pos.up(2))) continue; // Head clearance when jumping up

					double stepCost = 1.0 + (dy > 0 ? 0.55 : (dy < -1 ? 0.4 * Math.abs(dy) : 0.0));
					double tentativeG = current.g + stepCost;
					if (tentativeG < gScores.getOrDefault(next, Double.MAX_VALUE)) {
						cameFrom.put(next, current.pos);
						gScores.put(next, tentativeG);
						open.add(new Node(next, tentativeG, tentativeG + heuristic(next, goal)));
					}
					break; // Use highest valid landing height in this column
				}
			}
		}

		BlockPos cursor = bestClosest;
		while (cursor != null && !cursor.equals(start)) {
			path.add(cursor);
			cursor = cameFrom.get(cursor);
		}
		Collections.reverse(path);
	}

	private static boolean isStandable(World world, BlockPos feet) {
		BlockPos ground = feet.down();
		BlockState groundState = world.getBlockState(ground);
		if (groundState.isAir() || isHazardous(groundState)) return false;
		if (!groundState.isSolidBlock(world, ground) && !groundState.isOf(Blocks.FARMLAND)) {
			// Allow standing on slabs/stairs too via non-empty collision shape
			if (groundState.getCollisionShape(world, ground).isEmpty()) return false;
		}
		return isPassable(world, feet) && isPassable(world, feet.up());
	}

	private static boolean isPassable(World world, BlockPos pos) {
		BlockState state = world.getBlockState(pos);
		if (isHazardous(state)) return false;
		if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock) return true;
		return state.getCollisionShape(world, pos).isEmpty();
	}

	private static boolean isHazardous(BlockState state) {
		return state.isOf(Blocks.LAVA)
				|| state.isOf(Blocks.FIRE)
				|| state.isOf(Blocks.SOUL_FIRE)
				|| state.isOf(Blocks.MAGMA_BLOCK)
				|| state.isOf(Blocks.CACTUS)
				|| state.isOf(Blocks.SWEET_BERRY_BUSH)
				|| state.isOf(Blocks.WITHER_ROSE)
				|| state.isOf(Blocks.POWDER_SNOW);
	}

	private static double heuristic(BlockPos a, BlockPos b) {
		return Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY()) * 1.2 + Math.abs(a.getZ() - b.getZ());
	}

	private record Node(BlockPos pos, double g, double f) {
	}

	private boolean triggerBaritoneGoto(BlockPos pos) {
		try {
			Class<?> apiClass = Class.forName("baritone.api.BaritoneAPI");
			Object provider = apiClass.getMethod("getProvider").invoke(null);
			Object baritone = provider.getClass().getMethod("getPrimaryBaritone").invoke(provider);
			Object customGoal = baritone.getClass().getMethod("getCustomGoalProcess").invoke(baritone);
			Class<?> goalNearClass = Class.forName("baritone.api.pathing.goals.GoalNear");
			Object goal = goalNearClass.getConstructor(BlockPos.class, int.class).newInstance(pos, 2);
			Class<?> goalInterface = Class.forName("baritone.api.pathing.goals.Goal");
			Method setGoal = customGoal.getClass().getMethod("setGoalAndPath", goalInterface);
			setGoal.invoke(customGoal, goal);
			return true;
		} catch (Throwable ignored) {
			return false;
		}
	}

	private void cancelBaritone() {
		try {
			Class<?> apiClass = Class.forName("baritone.api.BaritoneAPI");
			Object provider = apiClass.getMethod("getProvider").invoke(null);
			Object baritone = provider.getClass().getMethod("getPrimaryBaritone").invoke(provider);
			Object pathing = baritone.getClass().getMethod("getPathingBehavior").invoke(baritone);
			pathing.getClass().getMethod("cancelEverything").invoke(pathing);
		} catch (Throwable ignored) {
		}
	}
}
