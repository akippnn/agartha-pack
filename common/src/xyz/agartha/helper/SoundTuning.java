package xyz.agartha.helper;

/**
 * Makes Sound Physics Remastered muffle less through walls, so voices stay audible in caves. At its default, one block
 * of stone removes 95% of the high frequencies.
 */
final class SoundTuning {
	private static final float BLOCK_ABSORPTION = 0.3F;

	private SoundTuning() {}

	/** Changes the setting unless the player already did. Returns false if the mod is missing. */
	static boolean apply() throws ReflectiveOperationException {
		Class<?> mod;
		try {
			mod = Class.forName("com.sonicether.soundphysics.SoundPhysicsMod");
		} catch (ClassNotFoundException e) {
			return false;
		}
		Object config = mod.getField("CONFIG").get(null);
		Object entry = config.getClass().getField("blockAbsorption").get(config);
		Class<?> type = config.getClass().getField("blockAbsorption").getType();
		if (!type.getMethod("get").invoke(entry).equals(type.getMethod("getDefault").invoke(entry))) return true;
		type.getMethod("set", Object.class).invoke(entry, BLOCK_ABSORPTION);
		type.getMethod("save").invoke(entry);
		return true;
	}
}
