package xyz.agartha.helper;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * The small window "Agartha" of the update program. It is the only class that uses Swing and runs in a process of
 * its own, never in the game. The calls come from the thread that works; the window only reacts to the buttons.
 */
public final class UpdateWindow extends WindowAdapter implements UpdateUi {
	private static final int ASKING = 1;
	private static final int DOWNLOADING = 2;
	private static final int FINISHED = 3;

	private final JPanel root = new JPanel(new BorderLayout(0, 10));
	private final JLabel title = new JLabel(" ");
	private final JLabel status = new JLabel(" ");
	private final JProgressBar bar = new JProgressBar(0, 1000);
	private final JTextPane list = new JTextPane();
	private final JScrollPane scroll = new JScrollPane(list);
	private final JButton first = new JButton();
	private final JButton second = new JButton();
	private final BlockingQueue<Boolean> answers = new LinkedBlockingQueue<>();
	private final CountDownLatch closed = new CountDownLatch(1);
	private volatile boolean skipped;
	private volatile int phase;
	private JFrame frame;

	/** @throws HeadlessException if there is no display */
	public UpdateWindow() {
		this(true);
	}

	/** @param show false builds the contents without a window, which is enough to draw them to a picture */
	UpdateWindow(boolean show) {
		if (show && GraphicsEnvironment.isHeadless()) throw new HeadlessException();
		try {
			UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		} catch (Exception e) {
			// The default look is fine.
		}
		title.setFont(title.getFont().deriveFont(Font.BOLD, 16f));
		bar.setVisible(false);
		root.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
		JPanel middle = new JPanel(new BorderLayout(0, 8));
		middle.setOpaque(false);
		middle.add(status, BorderLayout.NORTH);
		middle.add(bar, BorderLayout.SOUTH);
		list.setEditable(false);
		list.setFocusable(false);
		list.setMargin(new Insets(6, 8, 6, 8));
		scroll.setVisible(false);
		middle.add(scroll, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
		buttons.setOpaque(false);
		buttons.add(first);
		buttons.add(second);
		first.setVisible(false);
		second.setVisible(false);
		root.add(title, BorderLayout.NORTH);
		root.add(middle, BorderLayout.CENTER);
		root.add(buttons, BorderLayout.SOUTH);
		root.setPreferredSize(new Dimension(440, 150));
		first.addActionListener(event -> press(true));
		second.addActionListener(event -> press(false));
		if (show) onWindowThread(() -> {
			frame = new JFrame("Agartha");
			frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
			frame.addWindowListener(this);
			frame.setContentPane(root);
			frame.setResizable(false);
			frame.pack();
			frame.setLocationRelativeTo(null);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
		});
	}

	/** The contents of the window. */
	JComponent contents() {
		return root;
	}

	@Override
	public void title(String text) {
		onWindowThread(() -> title.setText(text));
	}

	@Override
	public void changes(List<String[]> changes) {
		if (changes.isEmpty()) return;
		onWindowThread(() -> {
			SimpleAttributeSet bold = new SimpleAttributeSet();
			StyleConstants.setBold(bold, true);
			SimpleAttributeSet grey = new SimpleAttributeSet();
			StyleConstants.setForeground(grey, Color.GRAY);
			StyledDocument text = list.getStyledDocument();
			String heading = "";
			try {
				for (String[] change : changes) {
					if (!change[0].equals(heading)) {
						String above = heading.isEmpty() ? "" : "\n";
						heading = change[0];
						String now = heading;
						long count = changes.stream().filter(other -> other[0].equals(now)).count();
						text.insertString(text.getLength(), above + heading + " (" + count + ")\n", bold);
					}
					text.insertString(text.getLength(), "   " + change[1], null);
					text.insertString(text.getLength(), "   " + change[2] + "\n", grey);
				}
			} catch (BadLocationException e) {
				throw new IllegalStateException(e);
			}
			list.setCaretPosition(0);
			scroll.setVisible(true);
			root.setPreferredSize(new Dimension(560, 420));
			if (frame != null) {
				frame.pack();
				frame.setLocationRelativeTo(null);
			}
		});
	}

	@Override
	public void status(String text) {
		onWindowThread(() -> {
			status.setText(text);
			bar.setVisible(false);
		});
	}

	@Override
	public void progress(long done, long total) {
		onWindowThread(() -> {
			bar.setVisible(true);
			bar.setValue(total <= 0 ? 0 : (int) Math.min(1000, done * 1000 / total));
			status.setText("Downloading: " + Math.round(done / 1e6) + " of " + Math.max(1, Math.round(total / 1e6)) + " MB");
		});
	}

	@Override
	public boolean ask(String question, String yes, String no) {
		onWindowThread(() -> {
			phase = ASKING;
			status.setText(question);
			show(first, yes);
			show(second, no);
		});
		try {
			boolean answer = answers.take();
			onWindowThread(() -> {
				first.setVisible(false);
				second.setVisible(false);
			});
			return answer;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	@Override
	public void skippable(boolean on) {
		onWindowThread(() -> {
			phase = on ? DOWNLOADING : 0;
			first.setVisible(false);
			if (on) show(second, "Skip for now");
			else second.setVisible(false);
		});
	}

	@Override
	public boolean skipped() {
		return skipped;
	}

	@Override
	public void finish(String message, boolean good) {
		onWindowThread(() -> {
			phase = FINISHED;
			status.setText("<html><body style='width: 330px'>" + message + "</body></html>");
			bar.setVisible(false);
			first.setVisible(false);
			show(second, "Close");
			second.requestFocusInWindow();
			if (frame != null) frame.setAlwaysOnTop(false);
		});
		try {
			if (good) closed.await(1, TimeUnit.MINUTES);
			else closed.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		onWindowThread(() -> {
			if (frame != null) frame.dispose();
		});
	}

	private void press(boolean yes) {
		if (phase == ASKING) answers.offer(yes);
		else if (phase == DOWNLOADING) {
			skipped = true;
			second.setEnabled(false);
		} else if (phase == FINISHED) closed.countDown();
	}

	/** The title bar's close button does what the second button does, except while files are replaced. */
	@Override
	public void windowClosing(WindowEvent event) {
		if (phase == ASKING) answers.offer(false);
		else if (phase == DOWNLOADING) skipped = true;
		else if (phase == FINISHED) closed.countDown();
	}

	private static void show(JButton button, String text) {
		button.setText(text);
		button.setEnabled(true);
		button.setVisible(true);
	}

	private static void onWindowThread(Runnable work) {
		try {
			if (SwingUtilities.isEventDispatchThread()) work.run();
			else SwingUtilities.invokeAndWait(work);
		} catch (InvocationTargetException e) {
			throw new IllegalStateException(e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
