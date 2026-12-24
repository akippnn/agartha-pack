package xyz.agartha.helper;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

/**
 * What the update program shows. Every method is called from the one thread that does the work, never from the
 * window's own thread. The window is an own class, so that a Java without {@code java.desktop} never loads it.
 */
interface UpdateUi {
	/** The first line, such as "Updating Agartha: 2 new mods". */
	void title(String text);

	/** The mods that change, sorted by heading: the heading, the name of the mod and what it does. */
	void changes(List<String[]> changes);

	/** What happens now. */
	void status(String text);

	/** Bytes of the download so far and in all. */
	void progress(long done, long total);

	/** Blocks until the player has chosen. Returns true for the first button. */
	boolean ask(String question, String yes, String no);

	/** Whether the player can stop the download from now on. */
	void skippable(boolean on);

	boolean skipped();

	/** Shows the last message and blocks until the player has closed it, or for a minute if all went well. */
	void finish(String message, boolean good);

	/** The window if there is a display and a Java that has one, or else a text only version. */
	static UpdateUi open() {
		try {
			return (UpdateUi) Class.forName("xyz.agartha.helper.UpdateWindow").getConstructor().newInstance();
		} catch (Throwable e) {
			System.out.println("No window: " + (e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e));
			return new UpdateText();
		}
	}
}
