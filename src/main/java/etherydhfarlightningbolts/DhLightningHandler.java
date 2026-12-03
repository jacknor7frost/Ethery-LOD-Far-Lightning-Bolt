package etherydhfarlightningbolts;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.api.distmarker.Dist;

import net.minecraft.client.Minecraft;

import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Random;
import java.awt.Color;

import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBoxGroupShading;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3d;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.api.DhApi;

@Mod.EventBusSubscriber(modid = EtheryDhFarlightningBoltMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class DhLightningHandler {
	private static final Map<Double, IDhApiRenderableBoxGroup> activeBolts = new HashMap<>();
	private static final Map<Double, Integer> boltAges = new HashMap<>();

	@SubscribeEvent
	public static void onClientTick(TickEvent.ClientTickEvent event) {
		Minecraft mc = Minecraft.getInstance();
		if (event.phase != TickEvent.Phase.END)
			return;
		if (mc.player == null || mc.level == null) {
			ThunderFlashPacket.pendingBolts.clear();
			activeBolts.clear();
			boltAges.clear();
			return;
		}

		// 1. Process incoming packets
		ThunderFlashPacket pkt;
		while ((pkt = ThunderFlashPacket.pendingBolts.poll()) != null) {
			double px = mc.player.getX();
			double py = mc.player.getY();
			double pz = mc.player.getZ();

			double distSq = (pkt.x - px) * (pkt.x - px) + (pkt.y - py) * (pkt.y - py) + (pkt.z - pz) * (pkt.z - pz);
			double minDist = Math.max(64.0, (mc.options.getEffectiveRenderDistance() - 1) * 16.0);

			if (distSq >= (minDist * minDist)) {
				spawnDhBolt(pkt.x, pkt.y, pkt.z);
			}
		}

		// 2. Age and remove old bolts (8 ticks feels crisp and snappy)
		List<Double> toRemove = new ArrayList<>();
		for (Map.Entry<Double, Integer> entry : boltAges.entrySet()) {
			int age = entry.getValue() + 1;
			if (age >= 8) {
				toRemove.add(entry.getKey());
			} else {
				entry.setValue(age);
			}
		}
		for (Double id : toRemove) {
			removeDhBolt(id);
			boltAges.remove(id);
		}
	}

	private static void spawnDhBolt(double x, double y, double z) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null)
			return;

		double id = x + (y * 1000) + (z * 1000000);
		if (activeBolts.containsKey(id))
			return;

		List<DhApiRenderableBox> boxes = new ArrayList<>();
		long seed = (long) id + System.currentTimeMillis();
		Random rand = new Random(seed);

		double totalHeight = 145.0;
		int segments = 22;
		double stepY = totalHeight / segments;

		double curX = x;
		double curY = y;
		double curZ = z;

		Color coreColor = new Color(255, 255, 255);
		Color glowColor = new Color(185, 220, 255, 145);

		// Subtle overall wind drift as the bolt climbs toward the cloud layer
		double driftX = (rand.nextDouble() - 0.5) * 0.8;
		double driftZ = (rand.nextDouble() - 0.5) * 0.8;

		for (int i = 0; i < segments; i++) {
			double progress = (double) i / segments; // 0.0 at ground -> 1.0 at sky
			double nextY = curY + stepY;

			// Tighter zig-zag near ground, wilder bends higher in the atmosphere
			double jitter = 1.8 + (progress * 5.5) + (rand.nextDouble() * 3.0);
			double nextX = curX + driftX + (rand.nextDouble() - 0.5) * jitter;
			double nextZ = curZ + driftZ + (rand.nextDouble() - 0.5) * jitter;

			// Natural taper: sharp tip at ground (0.35x), thicker trunk near clouds (1.15x)
			double taper = 0.35 + (progress * 0.80);
			drawLine(boxes, curX, curY, curZ, nextX, nextY, nextZ, 0.75 * taper, 0.32 * taper, glowColor, coreColor);

			// Spawn jagged multi-segment branches in the middle/upper atmosphere
			if (i > 3 && i < segments - 2 && rand.nextFloat() < 0.38f) {
				boolean isMajorBranch = rand.nextFloat() < 0.25f;
				spawnJaggedBranch(boxes, rand, curX, curY, curZ, isMajorBranch, glowColor, coreColor);
			}

			curX = nextX;
			curY = nextY;
			curZ = nextZ;
		}

		// Tiny vertical pinpoint contact spark where the bolt touches the ground
		boxes.add(new DhApiRenderableBox(
				new DhApiVec3d(x - 0.35, y, z - 0.35),
				new DhApiVec3d(x + 0.35, y + 1.1, z + 0.35),
				coreColor, EDhApiBlockMaterial.ILLUMINATED));
		boxes.add(new DhApiRenderableBox(
				new DhApiVec3d(x - 0.75, y, z - 0.75),
				new DhApiVec3d(x + 0.75, y + 0.7, z + 0.75),
				glowColor, EDhApiBlockMaterial.ILLUMINATED));

		IDhApiRenderableBoxGroup group = DhApi.Delayed.customRenderObjectFactory
				.createAbsolutePositionedGroup("ethery_farlightning:bolt_" + id, boxes);
		group.setBlockLight(15);
		group.setSkyLight(15);
		group.setShading(DhApiRenderableBoxGroupShading.getUnshaded());

		IDhApiLevelWrapper levelWrapper = DhApi.Delayed.worldProxy.getSinglePlayerLevel();
		if (levelWrapper != null && levelWrapper.getRenderRegister() != null) {
			levelWrapper.getRenderRegister().add(group);
			activeBolts.put(id, group);
			boltAges.put(id, 0);
		}
	}

	private static void spawnJaggedBranch(List<DhApiRenderableBox> boxes, Random rand, double startX, double startY, double startZ, boolean isMajor, Color glowColor, Color coreColor) {
		int branchSteps = isMajor ? (4 + rand.nextInt(3)) : (2 + rand.nextInt(2));
		double bx = startX;
		double by = startY;
		double bz = startZ;

		// Outward direction bias so branches fork away from the main trunk cleanly
		double dirX = (rand.nextDouble() - 0.5) * (isMajor ? 10.0 : 7.0);
		double dirZ = (rand.nextDouble() - 0.5) * (isMajor ? 10.0 : 7.0);
		double dropPerStep = (isMajor ? 7.0 : 5.5) + (rand.nextDouble() * 4.5);

		double baseGlow = isMajor ? 0.50 : 0.32;
		double baseCore = isMajor ? 0.13 : 0.08;

		for (int b = 0; b < branchSteps; b++) {
			double branchProgress = (double) b / branchSteps;
			double taper = 1.0 - (branchProgress * 0.65); // Narrows to a sharp tip

			double nextX = bx + dirX + (rand.nextDouble() - 0.5) * 4.0;
			double nextY = by - dropPerStep - (rand.nextDouble() * 2.5);
			double nextZ = bz + dirZ + (rand.nextDouble() - 0.5) * 4.0;

			drawLine(boxes, bx, by, bz, nextX, nextY, nextZ, baseGlow * taper, baseCore * taper, glowColor, coreColor);

			// Major branches have a chance to split into a tiny secondary sub-fork
			if (isMajor && b == 1 && rand.nextFloat() < 0.45f) {
				double subEndX = nextX + (rand.nextDouble() - 0.5) * 8.0;
				double subEndY = nextY - (5.0 + rand.nextDouble() * 6.0);
				double subEndZ = nextZ + (rand.nextDouble() - 0.5) * 8.0;
				drawLine(boxes, nextX, nextY, nextZ, subEndX, subEndY, subEndZ, 0.22, 0.05, glowColor, coreColor);
			}

			bx = nextX;
			by = nextY;
			bz = nextZ;
		}
	}

	private static void drawLine(List<DhApiRenderableBox> boxes, double x1, double y1, double z1, double x2, double y2, double z2, double glowRadius, double coreRadius, Color glowColor, Color coreColor) {
		double dx = x2 - x1;
		double dy = y2 - y1;
		double dz = z2 - z1;
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		int steps = Math.max(1, (int) Math.ceil(distance / 0.55));

		for (int s = 0; s < steps; s++) {
			double t = (double) s / steps;
			double bx = x1 + dx * t;
			double by = y1 + dy * t;
			double bz = z1 + dz * t;

			// Glow
			boxes.add(new DhApiRenderableBox(
					new DhApiVec3d(bx - glowRadius, by - 0.45, bz - glowRadius),
					new DhApiVec3d(bx + glowRadius, by + 0.45, bz + glowRadius),
					glowColor, EDhApiBlockMaterial.ILLUMINATED));
			// Core
			boxes.add(new DhApiRenderableBox(
					new DhApiVec3d(bx - coreRadius, by - 0.45, bz - coreRadius),
					new DhApiVec3d(bx + coreRadius, by + 0.45, bz + coreRadius),
					coreColor, EDhApiBlockMaterial.ILLUMINATED));
		}
	}

	private static void removeDhBolt(double id) {
		IDhApiRenderableBoxGroup group = activeBolts.remove(id);
		if (group != null) {
			IDhApiLevelWrapper levelWrapper = DhApi.Delayed.worldProxy.getSinglePlayerLevel();
			if (levelWrapper != null && levelWrapper.getRenderRegister() != null) {
				levelWrapper.getRenderRegister().remove(group.getId());
			}
		}
	}
}
