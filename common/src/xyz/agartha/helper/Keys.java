package xyz.agartha.helper;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Looks up what the player's controls are set to right now, for this mod and the others in the pack. */
final class Keys {
	static final String EMOTES = "key.emotecraft.fastchoose";
	static final String VOICE = "key.plasmovoice.settings";
	static final String FIRST_PERSON = "key.firstperson.toggle";
	static final String MODEL = "key.cpm.gestureMenu";

	private Keys() {}

	/** Returns null if the mod that owns the key is not installed. */
	static KeyMapping find(String name) {
		return KeyMapping.get(name);
	}

	/** Another action on the same key, or null. Debug keys are skipped because they only work together with F3. */
	static KeyMapping sharedWith(KeyMapping key) {
		if (key.isUnbound()) return null;
		for (KeyMapping other : Minecraft.getInstance().options.keyMappings) {
			if (other != key && !other.getName().startsWith("key.debug.") && other.same(key)) return other;
		}
		return null;
	}

	static void press(KeyMapping key) {
		KeyMapping.click(InputConstants.getKey(key.saveString()));
	}
}
