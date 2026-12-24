package xyz.agartha.helper;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lets players see themselves dance. In first person it shows their body for as long as they dance, or changes to third
 * person without the mod for that. Players who chose another camera keep it.
 */
final class DanceView {
	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final String EVENTS = "io.github.kosmx.emotes.api.events.client.ClientEmoteEvents";
	private static final String BODY = "dev.tr7zw.firstperson.api.FirstPersonAPI";

	private boolean showedBody;
	private boolean changedCamera;

	/** Follows Emotecraft's events. Without Emotecraft nothing happens. */
	void follow() {
		try {
			Class<?> events = Class.forName(EVENTS);
			listen(events, "EMOTE_PLAY", arguments -> isMe(arguments[2]), this::begin);
			listen(events, "EMOTE_STOP", arguments -> isMe(arguments[1]), this::end);
			listen(events, "LOCAL_EMOTE_STOP", arguments -> true, this::end);
		} catch (ClassNotFoundException e) {
			LOGGER.info("The view does not follow dances, because Emotecraft is not installed");
		} catch (ReflectiveOperationException | LinkageError e) {
			LOGGER.warn("The view does not follow dances with this version of Emotecraft", e);
		}
	}

	private interface Check {
		boolean test(Object[] arguments);
	}

	private static void listen(Class<?> events, String name, Check check, Runnable action) throws ReflectiveOperationException {
		Object event = events.getField(name).get(null);
		java.lang.reflect.ParameterizedType type = (java.lang.reflect.ParameterizedType) events.getField(name).getGenericType();
		Class<?> listener = (Class<?>) type.getActualTypeArguments()[0];
		Object proxy = Proxy.newProxyInstance(listener.getClassLoader(), new Class<?>[] {listener}, (self, method, arguments) -> {
			if (method.getDeclaringClass() == Object.class) return switch (method.getName()) {
				case "equals" -> self == arguments[0];
				case "hashCode" -> System.identityHashCode(self);
				default -> "Agartha dance view";
			};
			if (check.test(arguments)) Minecraft.getInstance().execute(action);
			return null;
		});
		for (Method method : event.getClass().getMethods()) {
			if (!method.getName().equals("register") || method.getParameterCount() != 1) continue;
			method.invoke(event, proxy);
			return;
		}
		throw new NoSuchMethodException("register");
	}

	private static boolean isMe(Object player) {
		var me = Minecraft.getInstance().player;
		return me != null && me.getUUID().equals((UUID) player);
	}

	private void begin() {
		Minecraft client = Minecraft.getInstance();
		if (showedBody || changedCamera || !client.options.getCameraType().isFirstPerson()) return;
		try {
			Class<?> body = Class.forName(BODY);
			if ((boolean) body.getMethod("isEnabled").invoke(null)) return;
			body.getMethod("setEnabled", boolean.class).invoke(null, true);
			showedBody = true;
		} catch (ReflectiveOperationException | LinkageError e) {
			client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
			changedCamera = true;
		}
	}

	/** Undoes only what {@link #begin} did. A camera the player changed meanwhile stays. */
	void end() {
		Minecraft client = Minecraft.getInstance();
		if (changedCamera && client.options.getCameraType() == CameraType.THIRD_PERSON_BACK) client.options.setCameraType(CameraType.FIRST_PERSON);
		changedCamera = false;
		if (!showedBody) return;
		showedBody = false;
		try {
			Class.forName(BODY).getMethod("setEnabled", boolean.class).invoke(null, false);
		} catch (ReflectiveOperationException | LinkageError e) {
			LOGGER.warn("Could not hide the body again", e);
		}
	}
}
