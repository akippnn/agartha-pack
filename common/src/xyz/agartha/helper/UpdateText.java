package xyz.agartha.helper;

import java.util.List;

/** The update program without a window: the same work, and what happens goes to the log of the program. */
final class UpdateText implements UpdateUi {
	private long shown = -1;

	@Override
	public void title(String text) {
		System.out.println(text);
	}

	@Override
	public void changes(List<String[]> changes) {
		for (String[] change : changes) System.out.println(change[0] + ": " + change[1]);
	}

	@Override
	public void status(String text) {
		System.out.println(text);
	}

	@Override
	public void progress(long done, long total) {
		long megabytes = Math.round(done / 1e6);
		if (megabytes == shown) return;
		shown = megabytes;
		System.out.println(megabytes + " of " + Math.round(total / 1e6) + " MB");
	}

	/** Nobody can answer, and the player has started the game on purpose. */
	@Override
	public boolean ask(String question, String yes, String no) {
		System.out.println(question + " yes");
		return true;
	}

	@Override
	public void skippable(boolean on) {}

	@Override
	public boolean skipped() {
		return false;
	}

	@Override
	public void finish(String message, boolean good) {
		System.out.println(message);
	}
}
