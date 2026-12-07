package com.chinchulines.core.scheduler;

import com.chinchulines.core.ChinchulinesCore;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Ejecuta tareas en el hilo del servidor después de N ticks (20 ticks = 1 segundo).
 *
 * <p>Las tareas pendientes se descartan al apagarse el servidor (en singleplayer eso pasa
 * cada vez que se sale del mundo). No guardes referencias a {@code ServerPlayer} dentro de
 * una tarea: guarda su UUID y búscalo de nuevo al ejecutarla.
 */
public final class TickScheduler {
	private static final List<Task> TASKS = new ArrayList<>();
	private static final List<Task> PENDING = new ArrayList<>();
	private static long currentTick;

	private TickScheduler() {
	}

	@FunctionalInterface
	public interface RepeatingAction {
		/**
		 * @param iteration empieza en 0
		 * @return {@code false} para cancelar las repeticiones que queden
		 */
		boolean run(MinecraftServer server, int iteration);
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(TickScheduler::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			TASKS.clear();
			PENDING.clear();
			currentTick = 0;
		});
	}

	/** Ejecuta {@code action} una vez, dentro de {@code delayTicks} ticks. */
	public static void schedule(int delayTicks, Consumer<MinecraftServer> action) {
		repeat(delayTicks, 1, 1, (server, iteration) -> {
			action.accept(server);
			return false;
		});
	}

	/** Ejecuta {@code action} {@code times} veces, cada {@code intervalTicks}, empezando dentro de {@code delayTicks}. */
	public static void repeat(int delayTicks, int intervalTicks, int times, RepeatingAction action) {
		if (times <= 0) {
			return;
		}
		PENDING.add(new Task(currentTick + Math.max(0, delayTicks), Math.max(1, intervalTicks), times, action));
	}

	private static void tick(MinecraftServer server) {
		currentTick++;
		TASKS.addAll(PENDING);
		PENDING.clear();

		Iterator<Task> it = TASKS.iterator();
		while (it.hasNext()) {
			Task task = it.next();
			if (currentTick < task.runAt) {
				continue;
			}

			boolean keepGoing;
			try {
				keepGoing = task.action.run(server, task.iteration++);
			} catch (RuntimeException e) {
				ChinchulinesCore.LOGGER.error("Error en una tarea programada", e);
				keepGoing = false;
			}

			task.remaining--;
			if (!keepGoing || task.remaining <= 0) {
				it.remove();
			} else {
				task.runAt = currentTick + task.interval;
			}
		}
	}

	private static final class Task {
		private long runAt;
		private final int interval;
		private int remaining;
		private int iteration;
		private final RepeatingAction action;

		private Task(long runAt, int interval, int remaining, RepeatingAction action) {
			this.runAt = runAt;
			this.interval = interval;
			this.remaining = remaining;
			this.action = action;
		}
	}
}
