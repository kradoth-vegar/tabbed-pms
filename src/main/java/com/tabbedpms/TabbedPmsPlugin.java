package com.tabbedpms;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Comparator;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.awt.Color;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.Friend;
import net.runelite.api.FriendContainer;
import net.runelite.api.GameState;
import net.runelite.api.MenuAction;
import net.runelite.api.events.MenuOpened;
import net.runelite.api.events.PostMenuSort;
import net.runelite.api.ScriptID;
import net.runelite.api.events.BeforeRender;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.ScriptCallbackEvent;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.input.KeyListener;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.input.MouseManager;
import net.runelite.client.input.MouseWheelListener;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.Text;

@Slf4j
@PluginDescriptor(
	name = "Tabbed Private Messages",
	internalName = "tabbed-pms",
	description = "WoW-style private message tabs, one per person, above the chatbox or in their own window",
	tags = {"pm", "private", "message", "chat", "tabs", "whisper"}
)
public class TabbedPmsPlugin extends Plugin implements KeyListener
{
	private static final int SCROLL_STEP = 3;
	private static final String PRESS_ENTER = "Press Enter to Chat";

	private static final int[] CHAT_FILTER_BUTTONS = {
		InterfaceID.Chatbox.CHAT_ALL,
		InterfaceID.Chatbox.CHAT_GAME,
		InterfaceID.Chatbox.CHAT_PUBLIC,
		InterfaceID.Chatbox.CHAT_PRIVATE,
		InterfaceID.Chatbox.CHAT_FRIENDSCHAT,
		InterfaceID.Chatbox.CHAT_CLAN,
		InterfaceID.Chatbox.CHAT_TRADE,
	};

	@Inject
	private Client client;

	@Inject
	private net.runelite.client.eventbus.EventBus eventBus;

	@Inject
	private ClientThread clientThread;

	@Inject
	private TabbedPmsConfig config;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private ChatboxTabsOverlay chatboxOverlay;

	@Inject
	private PmWindowOverlay windowOverlay;

	@Inject
	private PmRenderer renderer;

	@Inject
	@Getter
	private ChatConversationWidgets chatWidgets;

	/** The open conversation is drawn by the game itself (as text widgets) this frame. */
	@Getter
	private boolean conversationDrawnByGame;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private Gson gson;

	@Inject
	private net.runelite.client.plugins.PluginManager pluginManager;

	@Inject
	private net.runelite.client.Notifier notifier;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private ConfigManager configManager;

	@Inject
	private net.runelite.client.ui.overlay.tooltip.TooltipManager tooltipManager;

	@Inject
	private KeyManager keyManager;

	@Inject
	private MouseManager mouseManager;

	/** All conversations this session, keyed by standardized name. Closing a tab keeps its history. */
	private final Map<String, Conversation> conversations = new HashMap<>();
	/** Tabs currently shown, in the order they were opened. */
	private final List<Conversation> openTabs = new ArrayList<>();
	/** Every PM with everyone, for the All tab of the PM window. Only touched on the client thread. */
	private final Deque<PmMessage> allMessages = new ArrayDeque<>();
	@Getter
	private int allVersion;

	private Conversation active;
	private int scrollOffset;
	/** The separate PM window is collapsed to just its tabs. */
	@Getter
	/** Starts minimized: nothing shows in the split window until you pick a tab ("All" included). */
	private volatile boolean windowMinimized = true;

	// Side panel
	private TabbedPmsPanel panel;
	private NavigationButton navButton;
	private volatile boolean panelVisible;
	/** Key of the conversation open in the side panel, or null for the list. */
	private volatile String panelSelectedKey;
	/** The player Tab replies to after picking a conversation in the panel. */
	private volatile String panelReplyName;
	private volatile long panelSelectedAt;
	private volatile long activeSelectedAt;
	private volatile boolean panelDirty = true;
	private GameState lastGameState;
	private IconStore iconStore;
	private Emojis emojis;
	private int ticksSinceFriendRefresh;

	// History on disk
	private HistoryStore historyStore;
	private long loadedAccount = -1;
	private ScheduledFuture<?> saveFuture;

	/** Newest messages per conversation kept in memory; older ones stay on disk until asked for. */
	static final int MEMORY_MESSAGES = 500;

	/** Whether a chatbox input dialog (PM box, amount box, ...) is open. Updated every client tick. */
	private volatile boolean inputDialogOpen;
	/** Set when we swallow a Tab press, so the matching typed/released events are swallowed too. */
	private boolean swallowTab;

	// Chatbox takeover state (client thread)
	@Getter
	private boolean conversationInChatbox;
	@Getter
	private boolean inputReplaced;
	@Getter
	private Color inputNameColor = Color.BLACK;
	@Getter
	private Color inputHintColor = Color.BLUE;
	@Getter
	private boolean inputShadowed;
	private final Set<Integer> hiddenByUs = new HashSet<>();

	/**
	 * How the game lays out its chat lines, measured while they are visible so our conversation view can
	 * copy it exactly. All values are relative to the chat scroll area.
	 */
	@lombok.Value
	static class ChatLayout
	{
		int leftPad;
		int width;
		int lineHeight;
		int bottomGap;
		// How the game draws its chat lines, copied so ours look exactly the same
		int fontId;
		int xTextAlignment;
		int yTextAlignment;
		boolean shadowed;
	}

	@Getter
	private volatile ChatLayout chatLayout;

	/** widget id -> {naturalX, naturalY, parentWidth, parentHeight, height, appliedShift} */
	private final Map<Integer, int[]> shifted = new HashMap<>();

	private final MouseAdapter mouseListener = new MouseAdapter()
	{
		@Override
		public MouseEvent mousePressed(MouseEvent e)
		{
			if (e.getButton() == MouseEvent.BUTTON1
				&& ((e.isAltDown() && windowOverlay.startMove(e.getPoint())) || windowOverlay.startResize(e.getPoint())))
			{
				e.consume();
				return e;
			}
			if (e.getButton() == MouseEvent.BUTTON3 && e.isAltDown() && windowOverlay.resetIfOver(e.getPoint()))
			{
				e.consume();
				return e;
			}
			return handleMousePress(e);
		}

		@Override
		public MouseEvent mouseReleased(MouseEvent e)
		{
			if (windowOverlay.endMove() | windowOverlay.endResize())
			{
				e.consume();
				return e;
			}
			if (chatboxOverlay.scrollbarRelease())
			{
				e.consume();
				return e;
			}
			if (releaseTab(e))
			{
				e.consume();
				return e;
			}
			return consumeIfOverUs(e);
		}

		@Override
		public MouseEvent mouseDragged(MouseEvent e)
		{
			if (windowOverlay.dragMove(e.getPoint()) || windowOverlay.dragResize(e.getPoint())
				|| chatboxOverlay.scrollbarDrag(e.getPoint()) || dragTab(e.getPoint()))
			{
				e.consume();
			}
			return e;
		}

		@Override
		public MouseEvent mouseClicked(MouseEvent e)
		{
			return consumeIfOverUs(e);
		}
	};

	private final MouseWheelListener wheelListener = this::handleWheel;

	private volatile boolean notesKeyHeld;
	private volatile boolean namesKeyHeld;

	private final net.runelite.client.util.HotkeyListener notesKey = new net.runelite.client.util.HotkeyListener(() -> config.notesHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			notesKeyHeld = true;
		}

		@Override
		public void hotkeyReleased()
		{
			notesKeyHeld = false;
		}
	};

	private volatile boolean unlockKeyHeld;

	private final net.runelite.client.util.HotkeyListener unlockKey = new net.runelite.client.util.HotkeyListener(() -> config.unlockHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			unlockKeyHeld = true;
		}

		@Override
		public void hotkeyReleased()
		{
			unlockKeyHeld = false;
		}
	};

	/** Whether clicks on the tabs should go to the game instead. */
	private boolean tabsLocked()
	{
		switch (config.tabLock())
		{
			case BUTTON:
				return config.tabsLocked();
			case HOTKEY:
				return !unlockKeyHeld;
			default:
				return false;
		}
	}

	private void toggleLock()
	{
		configManager.setConfiguration(TabbedPmsConfig.GROUP, "tabsLockEngaged", !config.tabsLocked());
	}

	private final net.runelite.client.util.HotkeyListener namesKey = new net.runelite.client.util.HotkeyListener(() -> config.namesHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			namesKeyHeld = true;
		}

		@Override
		public void hotkeyReleased()
		{
			namesKeyHeld = false;
		}
	};

	@Provides
	TabbedPmsConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(TabbedPmsConfig.class);
	}

	@Override
	protected void startUp()
	{
		renderer.setIconLookup(this::iconOf);
		// "Save history" turned off in an older version means "Keep history: Nothing"
		if (configManager.getConfiguration(TabbedPmsConfig.GROUP, "keepHistory") == null
			&& "false".equals(configManager.getConfiguration(TabbedPmsConfig.GROUP, "saveHistory")))
		{
			configManager.setConfiguration(TabbedPmsConfig.GROUP, "keepHistory", HistoryRetention.NOTHING);
		}
		// Turned on while logged in: count the session from now
		renderer.setSessionStart(System.currentTimeMillis() / 1000 * 1000);
		chatWidgets.setOnMessage(name ->
		{
			openAndActivate(name);
			openPmInterface(name);
		});
		overlayManager.add(chatboxOverlay);
		overlayManager.add(windowOverlay);
		keyManager.registerKeyListener(this);
		keyManager.registerKeyListener(notesKey);
		keyManager.registerKeyListener(namesKey);
		keyManager.registerKeyListener(unlockKey);
		mouseManager.registerMouseListener(mouseListener);
		mouseManager.registerMouseWheelListener(wheelListener);

		try
		{
			historyStore = new HistoryStore(gson, getPluginDirectory());
			iconStore = new IconStore(client, renderer, getPluginDirectory().joinSegment("icons"), executor);
		}
		catch (IOException e)
		{
			log.warn("Unable to open the Tabbed Private Messages data folder; history will not be saved", e);
			historyStore = null;
			iconStore = new IconStore(client, renderer, null, executor);
		}
		renderer.setIconStore(iconStore);
		emojis = new Emojis(client, renderer, configManager, gson, pluginManager, iconStore, () -> panelDirty = true);
		emojis.load();
		emojis.updateState();
		eventBus.register(emojis);

		panel = new TabbedPmsPanel(this);
		// Started on the login screen: show the log-in text straight away
		clientThread.invokeLater(this::pushPanelNow);
		navButton = NavigationButton.builder()
			.tooltip("Tabbed Private Messages")
			.icon(navIcon())
			.priority(7)
			.panel(panel)
			.build();
		if (!config.hideSidebarIcon())
		{
			clientToolbar.addNavigation(navButton);
		}

		clientThread.invoke(() ->
		{
			client.refreshChat();
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				loadPinned();
				openPinnedTabs();
				loadHistory(client.getAccountHash());
			}
			panelDirty = true;
		});
	}

	@Override
	protected void shutDown()
	{
		if (emojis != null)
		{
			eventBus.unregister(emojis);
		}
		overlayManager.remove(chatboxOverlay);
		overlayManager.remove(windowOverlay);
		keyManager.unregisterKeyListener(this);
		keyManager.unregisterKeyListener(notesKey);
		keyManager.unregisterKeyListener(namesKey);
		keyManager.unregisterKeyListener(unlockKey);
		mouseManager.unregisterMouseListener(mouseListener);
		mouseManager.unregisterMouseWheelListener(wheelListener);
		clientToolbar.removeNavigation(navButton);
		if (saveFuture != null)
		{
			saveFuture.cancel(false);
			saveFuture = null;
		}

		clientThread.invoke(() ->
		{
			saveNow();
			restoreWidgets();
			resetState();
			loadedAccount = -1;
			client.refreshChat();
		});
	}

	/** Client thread. */
	private void resetState()
	{
		synchronized (this)
		{
			conversations.clear();
			openTabs.clear();
			active = null;
			scrollOffset = 0;
			// A new login starts with the split window minimized; click "All" or a tab to see messages
			windowMinimized = true;
		}
		allMessages.clear();
		allVersion++;
		panelSelectedKey = null;
		panelDirty = true;
		// Another account may use another chatbox style; measure again
		chatLayout = null;
	}

	// ------------------------------------------------------------------ events

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		final boolean outgoing;
		switch (event.getType())
		{
			case PRIVATECHAT:
			case MODPRIVATECHAT:
				outgoing = false;
				break;
			case PRIVATECHATOUT:
				outgoing = true;
				break;
			default:
				return;
		}

		String name = cleanName(event.getName());
		if (name.isEmpty())
		{
			return;
		}

		long timestamp = event.getTimestamp() > 0 ? event.getTimestamp() * 1000L : System.currentTimeMillis();
		PmMessage message = new PmMessage(timestamp, outgoing, name, cleanMessage(event.getMessage()));

		allMessages.addLast(message);
		while (allMessages.size() > MEMORY_MESSAGES)
		{
			allMessages.removeFirst();
		}
		allVersion++;

		boolean isNew;
		synchronized (this)
		{
			isNew = !conversations.containsKey(Text.standardize(name));
		}
		addMessage(name, message);
		updateIcon(name, chatIcon(event.getName()), !outgoing);
		panelDirty = true;
		if (message.getText().startsWith("!") && event.getMessageNode() != null)
		{
			// Possibly a chat command (!kc, !lvl, ...): RuneLite fills in the answer a moment later, so wait
			// for it before saving, and show it in the tab when it arrives
			pendingCommands.add(new PendingCommand(name, message, event.getMessageNode(), event.getMessage(),
				System.currentTimeMillis() + COMMAND_WAIT_MS));
		}
		else
		{
			persist(name, message);
		}
		if (isNew)
		{
			scheduleSave();
		}
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		String option = Text.removeTags(event.getMenuOption());
		if ("Message".equalsIgnoreCase(option))
		{
			// "Message" on the friends list etc.: the game opens its PM box. The tab only opens once a
			// message has actually been sent (the game never sends an empty one).
			return;
		}

		// Clicking one of the native chat filter buttons takes you back to the normal chat
		int button = -1;
		for (int i = 0; i < CHAT_FILTER_BUTTONS.length; i++)
		{
			if (CHAT_FILTER_BUTTONS[i] == event.getParam1())
			{
				button = i;
			}
		}
		if (button < 0 || isSplitWindow())
		{
			return;
		}

		boolean leftClickAction = isDefaultAction(CHAT_FILTER_BUTTONS[button], event.getMenuOption());
		if (conversationInChatbox && leftClickAction && client.getVarcIntValue(VarClientID.CHAT_VIEW) == chatViewFor(button))
		{
			// This tab is already the one under the conversation. Clicking it again would collapse the
			// chatbox; instead just close the conversation and show the tab.
			event.consume();
		}
		else if (leftClickAction)
		{
			// Learn which CHAT_VIEW value this button sets, in case the game's numbering differs
			learnChatViewFor = button;
			learnChatViewTicks = 5;
		}

		synchronized (this)
		{
			active = null;
		}
	}

	/** Best guess of the CHAT_VIEW value per filter button, corrected by watching clicks. */
	private final int[] chatViews = {0, 1, 2, 3, 4, 5, 6};
	private int learnChatViewFor = -1;
	private int learnChatViewTicks;

	private int chatViewFor(int button)
	{
		return chatViews[button];
	}

	/** Index of the Private button in CHAT_FILTER_BUTTONS. */
	private static final int PRIVATE_BUTTON = 3;

	/** While the game's own Private tab is showing, the messages are seen there, so nothing is unread. */
	private void markReadInPrivateTab()
	{
		if (!config.privateTabMarksRead() || conversationInChatbox
			|| client.getVarcIntValue(VarClientID.CHAT_VIEW) != chatViewFor(PRIVATE_BUTTON))
		{
			return;
		}
		Widget chatArea = client.getWidget(InterfaceID.Chatbox.CHATAREA);
		Widget chatDisplay = client.getWidget(InterfaceID.Chatbox.CHATDISPLAY);
		if (chatArea == null || chatArea.isHidden() || chatDisplay == null || chatDisplay.isSelfHidden())
		{
			return;
		}
		synchronized (this)
		{
			for (Conversation c : conversations.values())
			{
				if (c.getUnread() > 0)
				{
					c.setUnread(0);
					panelDirty = true;
				}
			}
		}
	}

	private boolean isDefaultAction(int widgetId, String option)
	{
		Widget w = client.getWidget(widgetId);
		String[] actions = w != null ? w.getActions() : null;
		if (actions == null)
		{
			return false;
		}
		String clicked = Text.removeTags(option);
		for (String action : actions)
		{
			if (action != null && !action.isEmpty())
			{
				// The first action is the left-click one
				return action.equalsIgnoreCase(clicked);
			}
		}
		return false;
	}

	/**
	 * Hides private messages from the normal chat when the user only wants them in tabs.
	 */
	@Subscribe
	public void onScriptCallbackEvent(ScriptCallbackEvent event)
	{
		if (!"chatFilterCheck".equals(event.getEventName()) || !config.showTabs())
		{
			return;
		}
		// With split chat on the PMs are in the split window, so the game's split lines keep only its own
		// messages (system update countdown, login notifications, broadcasts). The chatbox is left as the
		// game has it (its Private tab still lists them). With split chat off, "Show PMs in normal chat" decides
		boolean hide = buildingSplitLines ? isSplitWindow() : !isSplitWindow() && !config.showInNormalChat();
		if (!hide)
		{
			return;
		}

		int[] intStack = client.getIntStack();
		int intStackSize = client.getIntStackSize();
		ChatMessageType type = ChatMessageType.of(intStack[intStackSize - 2]);
		switch (type)
		{
			case PRIVATECHAT:
			case PRIVATECHATOUT:
			case MODPRIVATECHAT:
				intStack[intStackSize - 3] = 0;
				break;
			default:
				break;
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if ("runelite".equals(event.getGroup()) && "emojiplugin".equals(event.getKey()) && emojis != null)
		{
			emojis.updateState();
		}
		if (TabbedPmsConfig.GROUP.equals(event.getGroup()) && "keepHistory".equals(event.getKey()))
		{
			clientThread.invoke(() -> applyRetention(true));
		}
		if (TabbedPmsConfig.GROUP.equals(event.getGroup()) && "hideSidebarIcon".equals(event.getKey()))
		{
			SwingUtilities.invokeLater(() ->
			{
				clientToolbar.removeNavigation(navButton);
				if (!config.hideSidebarIcon())
				{
					clientToolbar.addNavigation(navButton);
				}
			});
		}
		if (TabbedPmsConfig.GROUP.equals(event.getGroup())
			&& ("showInNormalChat".equals(event.getKey()) || "showTabs".equals(event.getKey())))
		{
			clientThread.invoke(client::refreshChat);
		}
	}

	@Subscribe
	public void onClientTick(ClientTick tick)
	{
		checkPendingCommands(false);
		markShownRead();
		Widget mesLayer = client.getWidget(InterfaceID.Chatbox.MES_LAYER);
		inputDialogOpen = mesLayer != null && !mesLayer.isHidden();

		// Give the game a few frames to apply the click before reading the result
		if (learnChatViewFor >= 0 && --learnChatViewTicks <= 0)
		{
			int view = client.getVarcIntValue(VarClientID.CHAT_VIEW);
			Widget chatArea = client.getWidget(InterfaceID.Chatbox.CHATAREA);
			// Only learn from clicks that showed the tab, not ones that collapsed the chatbox
			if (chatArea != null && !chatArea.isHidden() && view >= 0 && view < 100)
			{
				chatViews[learnChatViewFor] = view;
			}
			learnChatViewFor = -1;
		}

		markReadInPrivateTab();

		if (panelDirty && panel != null)
		{
			pushPanelNow();
		}
	}

	private void pushPanelNow()
	{
		if (panel == null)
		{
			return;
		}
		panelDirty = false;
		PanelState state = buildPanelState();
		SwingUtilities.invokeLater(() -> panel.update(state));
	}

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		readGameSplitChat();
		trackOfflineTabs();
		// "Keep history": tidy what's shown about once a minute, and the saved files about once an hour
		if (++ticksSinceRetention % 100 == 0)
		{
			applyRetention(ticksSinceRetention % 6000 == 0);
		}
		if (emojis != null)
		{
			emojis.learnPending();
		}
		closeIdleTabs();

		// Friends' worlds change without an event we can rely on, so refresh now and then
		if (++ticksSinceFriendRefresh >= 5)
		{
			ticksSinceFriendRefresh = 0;
			trackNameChanges();
			panelDirty = true;
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState previous = lastGameState;
		lastGameState = event.getGameState();
		if (event.getGameState() == GameState.LOGGED_IN && previous != GameState.LOADING
			&& previous != GameState.HOPPING && previous != GameState.LOGGED_IN)
		{
			// A new login (not a teleport or world hop): older messages are from earlier sessions.
			// Message times are whole seconds, so start at the current second
			renderer.setSessionStart(System.currentTimeMillis() / 1000 * 1000);
		}
		switch (event.getGameState())
		{
			case LOGGED_IN:
				long account = client.getAccountHash();
				if (account != -1 && account != loadedAccount)
				{
					saveNow();
					resetState();
					loadPinned();
					openPinnedTabs();
					loadHistory(account);
				}
				panelDirty = true;
				break;
			case LOGIN_SCREEN:
			case LOGIN_SCREEN_AUTHENTICATOR:
			case CONNECTION_LOST:
				saveNow();
				// Ticks don't run outside the game, so refresh the panel right away
				pushPanelNow();
				break;
			default:
				break;
		}
	}

	// ------------------------------------------------------------------ Shift + hover: friend notes

	/**
	 * Shows the player's note from RuneLite's Friend Notes plugin while Shift is held over a tab.
	 * Called from the overlays' render (client thread), with hit boxes in canvas coordinates.
	 */
	private long lockHoverSince;
	private TabHit lockHovered;

	/** After hovering the lock stone for a second, explain what it does. */
	private void showLockTooltip(List<TabHit> hits)
	{
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX(), m.getY());
		TabHit lock = null;
		for (TabHit hit : hits)
		{
			if (hit.getArrow() == TabHit.LOCK && hit.getTab().contains(mouse))
			{
				lock = hit;
			}
		}
		boolean anyLock = hits.stream().anyMatch(h -> h.getArrow() == TabHit.LOCK);
		if (lock == null)
		{
			if (anyLock)
			{
				lockHovered = null;
			}
			return;
		}
		long now = System.currentTimeMillis();
		if (lockHovered == null || !lockHovered.getTab().equals(lock.getTab()))
		{
			lockHovered = lock;
			lockHoverSince = now;
		}
		if (now - lockHoverSince >= 1000)
		{
			tooltipManager.add(new net.runelite.client.ui.overlay.tooltip.Tooltip(tabsLocked()
				? "Unlock PM tabs<br>Locked tabs ignore clicks, so you don't open them by accident"
				: "Lock PM tabs<br>Locked tabs ignore clicks, so you don't open them by accident"));
		}
	}

	private Conversation tabHovered;
	private long tabHoverSince;

	/** After hovering an offline friend's greyed-out tab for a second, say that they're offline. */
	private void showOfflineTooltip(List<TabHit> hits)
	{
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX(), m.getY());
		Conversation over = null;
		for (TabHit hit : hits)
		{
			if (hit.getConversation() != null && hit.getArrow() == 0 && hit.getTab().contains(mouse))
			{
				over = hit.getConversation();
			}
		}
		if (over == null)
		{
			if (hits.stream().anyMatch(h -> h.getConversation() != null))
			{
				tabHovered = null;
			}
			return;
		}
		long now = System.currentTimeMillis();
		if (over != tabHovered)
		{
			tabHovered = over;
			tabHoverSince = now;
		}
		long offlineSince = over.getOfflineSince();
		if (now - tabHoverSince >= 1000 && offlineSince != 0
			&& now - offlineSince >= Conversation.OFFLINE_GREY_AFTER_MS)
		{
			// The same box as the notes and previous names: the name, then "Offline"
			String name = over.getDisplayName();
			net.runelite.client.ui.overlay.components.PanelComponent box = tooltipPanel;
			box.getChildren().clear();
			box.setBackgroundColor(config.tooltipBackground());
			java.awt.FontMetrics fm = tooltipMetrics();
			box.setPreferredSize(new java.awt.Dimension(Math.max(80, Math.min(260, fm.stringWidth(name) + 12)), 0));
			box.getChildren().add(net.runelite.client.ui.overlay.components.TitleComponent.builder()
				.text(name)
				.color(config.tooltipNameColor())
				.build());
			box.getChildren().add(net.runelite.client.ui.overlay.components.LineComponent.builder()
				.left("Offline")
				.leftColor(new Color(160, 160, 160))
				.build());
			tooltipManager.add(new net.runelite.client.ui.overlay.tooltip.Tooltip(new TooltipBox(box, config.tooltipBackground())));
		}
	}

	void showNoteTooltip(List<TabHit> hits)
	{
		showLockTooltip(hits);
		boolean notes = notesKeyHeld;
		boolean names = namesKeyHeld;
		if (!notes && !names)
		{
			// The note/name box already says when they're offline
			showOfflineTooltip(hits);
			return;
		}
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX(), m.getY());
		for (TabHit hit : hits)
		{
			Conversation c = hit.getConversation();
			if (c == null || !hit.getTab().contains(mouse))
			{
				continue;
			}

			String name = c.getDisplayName();
			Color textColor = config.tooltipTextColor();
			Color dim = new Color(textColor.getRed(), textColor.getGreen(), textColor.getBlue(), 150);
			List<String[]> rows = new ArrayList<>(); // {text, "t" text | "d" dim | "on" online | "off" offline}

			FriendContainer friends = client.getFriendContainer();
			Friend friend = friends != null ? friends.findByName(name) : null;
			if (friend != null)
			{
				rows.add(friend.getWorld() > 0 ? new String[]{"World " + friend.getWorld(), "on"} : new String[]{"Offline", "off"});
				c.addPreviousName(cleanName(friend.getPrevName()));
			}

			if (notes)
			{
				String note = configManager.getConfiguration("friendNotes", "note_" + Text.toJagexName(name));
				if (note != null && !note.trim().isEmpty())
				{
					rows.add(new String[]{escapeTags(note.trim()), "t"});
				}
				else
				{
					rows.add(new String[]{"No note (add one with the Friend Notes plugin)", "d"});
				}
			}

			if (names)
			{
				List<String> previous = c.getPreviousNames();
				if (previous.isEmpty())
				{
					rows.add(new String[]{"No previous names known", "d"});
				}
				else
				{
					rows.add(new String[]{"Previous names:", "d"});
					for (int i = previous.size() - 1; i >= 0; i--)
					{
						rows.add(new String[]{escapeTags(previous.get(i)), "t"});
					}
				}
			}

			// Reuse one panel: it sizes its background from the previous frame's layout
			net.runelite.client.ui.overlay.components.PanelComponent box = tooltipPanel;
			box.getChildren().clear();
			box.setBackgroundColor(config.tooltipBackground());
			java.awt.FontMetrics fm = tooltipMetrics();
			int width = fm.stringWidth(name);
			for (String[] row : rows)
			{
				width = Math.max(width, fm.stringWidth(row[0]));
			}
			box.setPreferredSize(new java.awt.Dimension(Math.max(80, Math.min(260, width + 12)), 0));
			box.getChildren().add(net.runelite.client.ui.overlay.components.TitleComponent.builder()
				.text(name)
				.color(config.tooltipNameColor())
				.build());
			for (String[] row : rows)
			{
				Color color;
				switch (row[1])
				{
					case "on":
						color = new Color(60, 200, 90);
						break;
					case "off":
						color = new Color(160, 160, 160);
						break;
					case "d":
						color = dim;
						break;
					default:
						color = textColor;
				}
				box.getChildren().add(net.runelite.client.ui.overlay.components.LineComponent.builder()
					.left(row[0])
					.leftColor(color)
					.build());
			}
			tooltipManager.add(new net.runelite.client.ui.overlay.tooltip.Tooltip(new TooltipBox(box, config.tooltipBackground())));
			return;
		}
	}

	private final net.runelite.client.ui.overlay.components.PanelComponent tooltipPanel = new net.runelite.client.ui.overlay.components.PanelComponent();

	private static java.awt.FontMetrics tooltipMetrics()
	{
		BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		try
		{
			return g.getFontMetrics(net.runelite.client.ui.FontManager.getRunescapeFont());
		}
		finally
		{
			g.dispose();
		}
	}

	private static String escapeTags(String s)
	{
		// Tooltips only understand colour tags, so just drop anything that looks like a tag
		return Text.removeTags(s);
	}

	/**
	 * Records friends' previous names, and when a friend has changed name, moves the conversation
	 * under the old name into the one under the new name. Client thread.
	 */
	private void trackNameChanges()
	{
		FriendContainer friends = client.getFriendContainer();
		if (friends == null)
		{
			return;
		}

		boolean changed = false;
		for (Friend friend : friends.getMembers())
		{
			if (friend == null || friend.getName() == null)
			{
				continue;
			}
			String name = cleanName(friend.getName());
			String prev = cleanName(friend.getPrevName());
			if (prev.isEmpty() || name.isEmpty())
			{
				continue;
			}

			String key = Text.standardize(name);
			String oldKey = Text.standardize(prev);
			if (key.equals(oldKey))
			{
				continue;
			}

			synchronized (this)
			{
				Conversation current = conversations.get(key);
				Conversation old = conversations.get(oldKey);
				if (old != null && old != current)
				{
					// Same player, new name: keep one conversation under the new name
					if (current == null)
					{
						conversations.remove(oldKey);
						conversations.put(key, old);
						old.setDisplayName(name);
						current = old;
					}
					else
					{
						current.prependAll(old.getMessages(), MEMORY_MESSAGES);
						current.setStoredCount(current.getStoredCount() + old.getStoredCount());
						for (String n : old.getPreviousNames())
						{
							current.addPreviousName(n);
						}
						current.setUnread(current.getUnread() + old.getUnread());
						int idx = openTabs.indexOf(old);
						if (idx >= 0)
						{
							openTabs.remove(old);
							if (!openTabs.contains(current))
							{
								openTabs.add(Math.min(idx, openTabs.size()), current);
							}
						}
						if (active == old)
						{
							active = current;
						}
						conversations.remove(oldKey);
					}
					changed = true;
					if (historyStore != null && keepsHistory() && loadedAccount != -1)
					{
						long account = loadedAccount;
						executor.execute(() -> historyStore.mergeInto(account, oldKey, key));
					}
				}
				if (current != null && !current.getPreviousNames().contains(prev))
				{
					current.addPreviousName(prev);
					changed = true;
				}
			}
		}
		if (changed)
		{
			rebuildAllMessages();
			panelDirty = true;
			scheduleSave();
		}
	}

	// ------------------------------------------------------------------ tab right-click menu

	private TabHit tabAt(Point p)
	{
		for (TabSurface surface : surfaces())
		{
			for (TabHit hit : surface.getTabHits())
			{
				if (hit.getTab().contains(p))
				{
					return hit;
				}
			}
		}
		return null;
	}

	/**
	 * The "Message" option on a conversation line is only for the right-click menu. Keep it from being the
	 * left-click option, so a left click on the chat does what it normally does (with a transparent,
	 * click-through chatbox: walk there).
	 */
	@Subscribe
	public void onPostMenuSort(PostMenuSort event)
	{
		if (client.isMenuOpen())
		{
			return;
		}
		net.runelite.api.MenuEntry[] entries = client.getMenuEntries();
		if (entries.length < 2)
		{
			return;
		}
		// Our "Message" entry on a conversation line, and its target (the player's name)
		String lineTarget = null;
		for (net.runelite.api.MenuEntry entry : entries)
		{
			if (chatWidgets.isLine(entry.getWidget()))
			{
				lineTarget = entry.getTarget();
				break;
			}
		}
		if (lineTarget == null)
		{
			return;
		}
		// Like the game's own chat names, the options on a line (ours and those other plugins add for the
		// same name, e.g. Lookup) are right-click only: move them all to the bottom, so the left click
		// walks (click-through chatbox) or does nothing, with no mouse-over text
		java.util.List<net.runelite.api.MenuEntry> lineEntries = new java.util.ArrayList<>();
		java.util.List<net.runelite.api.MenuEntry> others = new java.util.ArrayList<>();
		for (net.runelite.api.MenuEntry entry : entries)
		{
			net.runelite.api.MenuAction type = entry.getType();
			boolean onLine = chatWidgets.isLine(entry.getWidget())
				|| (lineTarget.equals(entry.getTarget()) && type != net.runelite.api.MenuAction.WALK
					&& type != net.runelite.api.MenuAction.CANCEL);
			(onLine ? lineEntries : others).add(entry);
		}
		if (others.isEmpty() || lineEntries.isEmpty()
			|| !lineEntries.contains(entries[entries.length - 1]))
		{
			return;
		}
		lineEntries.addAll(others);
		client.setMenuEntries(lineEntries.toArray(new net.runelite.api.MenuEntry[0]));
	}

	@Subscribe
	public void onMenuOpened(MenuOpened event)
	{
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX(), m.getY());
		if (tabsLocked())
		{
			return;
		}
		// A player's line in the split window: the same name options as on a chat line
		String linePlayer = isSplitWindow() && config.showTabs() ? windowOverlay.playerAt(mouse) : null;
		if (linePlayer != null && tabAt(mouse) == null)
		{
			addPlayerOptions(linePlayer);
			return;
		}
		TabHit hit = tabAt(mouse);
		if (hit == null || hit.getConversation() == null || hit.getArrow() != 0)
		{
			return;
		}

		Conversation c = hit.getConversation();
		String name = c.getDisplayName();
		String target = "<col=ff9040>" + name + "</col>";

		// Our options go on top; the game's own entries stay in the menu below them
		// Entries are added bottom-up: the last one created ends up on top
		client.createMenuEntry(-1)
			.setOption("Close")
			.setTarget(target)
			.setType(MenuAction.RUNELITE)
			.onClick(e -> closeTab(c));
		client.createMenuEntry(-1)
			.setOption(isPinned(c) ? "Unpin" : "Pin")
			.setTarget(target)
			.setType(MenuAction.RUNELITE)
			.onClick(e -> togglePin(c));

		net.runelite.api.MenuEntry message = client.createMenuEntry(-1)
			.setOption("Message")
			.setTarget(target)
			// Looks like the "Message" option on a name in the chatbox while other plugins see it, so they
			// add their own options for this player (Hiscore lookup, notes, ...) just like on a chat line
			.setType(MenuAction.CC_OP)
			.setIdentifier(1)
			.setParam0(-1)
			.setParam1(InterfaceID.Chatbox.SCROLLAREA);
		eventBus.post(new net.runelite.api.events.MenuEntryAdded(message));
		// ...then make it our own option, handled here: it only opens the PM box, nothing is sent
		message.setType(MenuAction.RUNELITE)
			.setIdentifier(0)
			.setParam1(0)
			.onClick(e ->
			{
				openAndActivate(name);
				openPmInterface(name);
			});
	}

	/** "Message" plus what other plugins add for a player (Lookup and so on), as on a name in the chatbox. */
	private void addPlayerOptions(String name)
	{
		String target = "<col=ff9040>" + name + "</col>";
		net.runelite.api.MenuEntry message = client.createMenuEntry(-1)
			.setOption("Message")
			.setTarget(target)
			.setType(MenuAction.CC_OP)
			.setIdentifier(1)
			.setParam0(-1)
			.setParam1(InterfaceID.Chatbox.SCROLLAREA);
		eventBus.post(new net.runelite.api.events.MenuEntryAdded(message));
		message.setType(MenuAction.RUNELITE)
			.setIdentifier(0)
			.setParam1(0)
			.onClick(e ->
			{
				openAndActivate(name);
				openPmInterface(name);
			});
	}

	// ------------------------------------------------------------------ history (client thread)

	private void loadHistory(long account)
	{
		loadedAccount = account;
		if (historyStore == null || account == -1)
		{
			return;
		}
		if (!keepsHistory())
		{
			// "Keep history: Nothing": nothing saved should be left
			executor.execute(() -> historyStore.deleteAll(account));
			return;
		}
		long cutoff = config.keepHistory().cutoff(System.currentTimeMillis());
		executor.execute(() ->
		{
			if (cutoff > 0)
			{
				historyStore.prune(account, cutoff);
			}
			List<HistoryStore.Loaded> loaded = historyStore.load(account, MEMORY_MESSAGES);
			clientThread.invoke(() -> mergeHistory(account, loaded));
		});
	}

	private void mergeHistory(long account, List<HistoryStore.Loaded> loaded)
	{
		if (account != loadedAccount)
		{
			return;
		}

		synchronized (this)
		{
			for (HistoryStore.Loaded l : loaded)
			{
				if (l.name == null || l.name.isEmpty())
				{
					continue;
				}
				Conversation conversation = conversations.computeIfAbsent(l.key, k -> new Conversation(l.name));

				// Messages that arrived since login may already be in the file; don't show them twice
				Set<String> present = new HashSet<>();
				for (PmMessage m : conversation.getMessages())
				{
					present.add(m.getTimestamp() + "|" + m.isOutgoing() + "|" + m.getText());
				}
				List<PmMessage> older = new ArrayList<>();
				for (HistoryStore.SavedMessage sm : l.recent)
				{
					if (!present.contains(HistoryStore.id(sm)))
					{
						older.add(new PmMessage(sm.t, sm.o, conversation.getDisplayName(), sm.x, sm.r));
					}
				}
				conversation.prependAll(older, MEMORY_MESSAGES);
				conversation.setStoredCount(Math.max(conversation.getStoredCount(), l.total));
				l.previousNames.forEach(conversation::addPreviousName);
				if (l.icon != null && conversation.getIcon() < 0)
				{
					conversation.setIcon(l.icon);
				}
			}
		}
		rebuildAllMessages();
		openPinnedTabs();
		panelDirty = true;
	}

	private void rebuildAllMessages()
	{
		List<PmMessage> everything = new ArrayList<>();
		for (Conversation c : getConversations())
		{
			everything.addAll(c.getMessages());
		}
		everything.sort(Comparator.comparingLong(PmMessage::getTimestamp));
		allMessages.clear();
		int from = Math.max(0, everything.size() - MEMORY_MESSAGES);
		allMessages.addAll(everything.subList(from, everything.size()));
		allVersion++;
	}

	/**
	 * Appends one message to its conversation's file, and trims the file if it has grown past the
	 * configured limit. Client thread.
	 */
	private void persist(String name, PmMessage message)
	{
		if (historyStore == null || !keepsHistory() || loadedAccount == -1)
		{
			return;
		}

		String key = Text.standardize(name);
		Conversation conversation;
		synchronized (this)
		{
			conversation = conversations.get(key);
		}
		if (conversation == null)
		{
			return;
		}

		long account = loadedAccount;
		HistoryStore.SavedMessage saved = new HistoryStore.SavedMessage(message.getTimestamp(), message.isOutgoing(), message.getText(),
			message.getRich());
		executor.execute(() -> historyStore.append(account, key, saved));

		int stored = conversation.getStoredCount() + 1;
		int limit = config.historyLimit().getLimit();
		// Trim in batches rather than rewriting the file for every message
		if (limit > 0 && stored > limit + Math.max(20, limit / 10))
		{
			executor.execute(() -> historyStore.trim(account, key, limit));
			stored = limit;
		}
		conversation.setStoredCount(stored);
	}

	/** Whether PMs are saved ("Keep history" is not "Nothing"). */
	private boolean keepsHistory()
	{
		return config.keepHistory() != HistoryRetention.NOTHING;
	}

	private int ticksSinceRetention;

	/**
	 * Applies "Keep history": drops messages older than it allows from memory (and, with {@code disk}, from the
	 * saved files), or with "Nothing" deletes the saved history. Client thread.
	 */
	private void applyRetention(boolean disk)
	{
		long account = loadedAccount;
		HistoryRetention keep = config.keepHistory();
		if (keep == HistoryRetention.NOTHING)
		{
			// This session's messages stay on screen; nothing stays on disk
			if (disk && historyStore != null && account != -1)
			{
				executor.execute(() -> historyStore.deleteAll(account));
			}
			return;
		}
		long cutoff = keep.cutoff(System.currentTimeMillis());
		if (cutoff <= 0)
		{
			return;
		}
		boolean changed = false;
		for (Conversation c : getConversations())
		{
			changed |= c.removeOlderThan(cutoff);
		}
		if (changed)
		{
			rebuildAllMessages();
			panelDirty = true;
		}
		if (disk && historyStore != null && account != -1)
		{
			executor.execute(() -> historyStore.prune(account, cutoff));
		}
	}

	/** Called from the panel (EDT): delete all saved history for the logged-in account, and what is shown. */
	void deleteAllHistory()
	{
		clientThread.invoke(() ->
		{
			long account = loadedAccount;
			synchronized (this)
			{
				for (Conversation c : conversations.values())
				{
					c.clear();
					c.setStoredCount(0);
					c.setUnread(0);
				}
			}
			rebuildAllMessages();
			if (historyStore != null && account != -1)
			{
				executor.execute(() -> historyStore.deleteAll(account));
			}
			panelDirty = true;
		});
	}

	/** Saves the small index of names soon, batching several changes into one write. */
	private void scheduleSave()
	{
		if (historyStore == null || !keepsHistory())
		{
			return;
		}
		if (saveFuture == null || saveFuture.isDone())
		{
			saveFuture = executor.schedule(() -> clientThread.invoke(this::saveNow), 2, TimeUnit.SECONDS);
		}
	}

	/** Writes the index of conversations (names and previous names). Messages are saved as they arrive. */
	private void saveNow()
	{
		checkPendingCommands(true);
		if (historyStore == null || !keepsHistory() || loadedAccount == -1)
		{
			return;
		}

		HistoryStore.Index index = new HistoryStore.Index();
		for (Map.Entry<String, Conversation> e : conversationEntries())
		{
			Conversation c = e.getValue();
			if (c.getStoredCount() == 0 && c.isEmpty() && c.getPreviousNames().isEmpty())
			{
				continue;
			}
			HistoryStore.IndexEntry entry = new HistoryStore.IndexEntry();
			entry.name = c.getDisplayName();
			entry.previousNames = c.getPreviousNames();
			entry.icon = c.getIcon() >= 0 ? c.getIcon() : null;
			index.conversations.put(e.getKey(), entry);
		}

		long account = loadedAccount;
		executor.execute(() -> historyStore.saveIndex(account, index));
	}

	/** Called from the panel (EDT): older messages than the {@code alreadyShown} newest ones. */
	void loadOlder(String key, int alreadyShown, int count, java.util.function.Consumer<List<PmMessage>> callback)
	{
		long account = loadedAccount;
		if (historyStore == null || !keepsHistory() || account == -1)
		{
			SwingUtilities.invokeLater(() -> callback.accept(new ArrayList<>()));
			return;
		}
		executor.execute(() ->
		{
			String name;
			synchronized (this)
			{
				Conversation c = conversations.get(key);
				name = c != null ? c.getDisplayName() : key;
			}
			List<PmMessage> older = new ArrayList<>();
			for (HistoryStore.SavedMessage sm : historyStore.readOlder(account, key, alreadyShown, count))
			{
				older.add(new PmMessage(sm.t, sm.o, name, sm.x, sm.r));
			}
			SwingUtilities.invokeLater(() -> callback.accept(older));
		});
	}

	/**
	 * Called from the panel (EDT): the messages in one conversation containing the text, across its saved
	 * history and this session, oldest first. The callback runs on the EDT.
	 */
	void searchConversation(String key, String query, java.util.function.Consumer<List<PmMessage>> callback)
	{
		String q = query.toLowerCase(java.util.Locale.ROOT);
		long account = loadedAccount;
		String name;
		List<PmMessage> inMemory;
		synchronized (this)
		{
			Conversation c = conversations.get(key);
			name = c != null ? c.getDisplayName() : key;
			inMemory = c != null ? new ArrayList<>(c.getMessages()) : new ArrayList<>();
		}
		boolean onDisk = historyStore != null && keepsHistory() && account != -1;
		executor.execute(() ->
		{
			Map<String, PmMessage> found = new java.util.LinkedHashMap<>();
			if (onDisk)
			{
				for (HistoryStore.SavedMessage sm : historyStore.readAll(account, key))
				{
					if (sm.x != null && sm.x.toLowerCase(java.util.Locale.ROOT).contains(q))
					{
						found.put(HistoryStore.id(sm), new PmMessage(sm.t, sm.o, name, sm.x, sm.r));
					}
				}
			}
			// This session's messages too (with "Keep history: Nothing" they are the only ones)
			for (PmMessage m : inMemory)
			{
				if (m.getText().toLowerCase(java.util.Locale.ROOT).contains(q))
				{
					found.putIfAbsent(m.getTimestamp() + "|" + m.isOutgoing() + "|" + m.getText(), m);
				}
			}
			List<PmMessage> result = new ArrayList<>(found.values());
			result.sort(Comparator.comparingLong(PmMessage::getTimestamp));
			SwingUtilities.invokeLater(() -> callback.accept(result));
		});
	}

	/** Called from the panel (EDT): conversations with a message containing the text, across all history. */
	void searchHistory(String query, java.util.function.Consumer<Set<String>> callback)
	{
		long account = loadedAccount;
		if (historyStore == null || !keepsHistory() || account == -1)
		{
			return;
		}
		executor.execute(() ->
		{
			Set<String> hits = historyStore.search(account, query);
			SwingUtilities.invokeLater(() -> callback.accept(hits));
		});
	}

	// ------------------------------------------------------------------ side panel

	private synchronized List<Conversation> getConversations()
	{
		return new ArrayList<>(conversations.values());
	}

	/** Client thread. */
	private PanelState buildPanelState()
	{
		FriendContainer friends = client.getFriendContainer();
		List<PanelState.Summary> summaries = new ArrayList<>();
		PanelState.Summary selected = null;
		List<PmMessage> selectedMessages = new ArrayList<>();
		String selectedKey = panelSelectedKey;

		List<Conversation> openList = getOpenTabs();
		for (Map.Entry<String, Conversation> e : conversationEntries())
		{
			Conversation c = e.getValue();
			PmMessage last = c.getLast();
			if (last == null && !e.getKey().equals(selectedKey) && !openList.contains(c))
			{
				continue;
			}

			int world = -1;
			if (friends != null)
			{
				Friend f = friends.findByName(c.getDisplayName());
				if (f != null)
				{
					world = f.getWorld();
				}
			}

			PanelState.Summary s = new PanelState.Summary(
				e.getKey(),
				c.getDisplayName(),
				world,
				last != null ? last.getTimestamp() : 0,
				last != null ? last.getText() : "",
				last != null && last.isOutgoing(),
				c.getUnread(),
				openList.contains(c),
				c.getStoredCount(),
				renderer.iconImage(c.getIcon()));
			summaries.add(s);

			if (e.getKey().equals(selectedKey))
			{
				selected = s;
				selectedMessages = c.getMessages();
			}
		}
		summaries.sort(Comparator.comparingLong(PanelState.Summary::getLastTime).reversed());

		String own = client.getGameState() == GameState.LOGGED_IN ? renderer.ownName() : "";
		int ownWorld = client.getGameState() == GameState.LOGGED_IN ? client.getWorld() : 0;
		List<PanelState.OnlineFriend> online = new ArrayList<>();
		if (friends != null && client.getGameState() == GameState.LOGGED_IN)
		{
			for (Friend f : friends.getMembers())
			{
				if (f != null && f.getName() != null && f.getWorld() > 0)
				{
					online.add(new PanelState.OnlineFriend(cleanName(f.getName()), f.getWorld()));
				}
			}
			online.sort(Comparator.comparing(f -> f.getName().toLowerCase(java.util.Locale.ROOT)));
		}

		GameState gameState = client.getGameState();
		// Loading and hopping count as logged in, so the panel doesn't flicker on teleports and world hops
		boolean loggedIn = gameState == GameState.LOGGED_IN || gameState == GameState.LOADING
			|| gameState == GameState.HOPPING;
		if (!loggedIn)
		{
			return new PanelState("", 0, java.util.Collections.emptyList(), null, java.util.Collections.emptyList(),
				java.util.Collections.emptyList(), false);
		}
		return new PanelState(own, ownWorld, summaries, selected, selectedMessages, online, true);
	}

	private synchronized List<Map.Entry<String, Conversation>> conversationEntries()
	{
		return new ArrayList<>(conversations.entrySet());
	}

	void setPanelVisible(boolean visible)
	{
		panelVisible = visible;
		panelDirty = true;
	}

	/** Called from the panel (EDT). Null goes back to the list. */
	void selectConversation(String key)
	{
		panelSelectedKey = key;
		if (key != null)
		{
			synchronized (this)
			{
				Conversation c = conversations.get(key);
				if (c != null)
				{
					// Makes Tab reply to this player, without opening a tab above the chat.
					// Reading it in the panel doesn't mark the tab read; that's left to the tab itself.
					panelReplyName = c.getDisplayName();
					panelSelectedAt = System.nanoTime();
				}
			}
		}
		else
		{
			panelReplyName = null;
		}
		panelDirty = true;

		// Give keyboard focus back to the game, so Tab reaches it instead of the side panel
		java.awt.Canvas canvas = client.getCanvas();
		if (canvas != null)
		{
			canvas.requestFocusInWindow();
		}
	}

	/** Called from the panel (EDT). */
	void startConversation(String name)
	{
		String clean = Text.toJagexName(name).trim();
		if (clean.isEmpty())
		{
			return;
		}
		// Just the game's PM box: the tab opens once a message has been sent
		openPmInterface(clean);
	}

	/** Opens the game's own "Send private message to ..." box. */
	void openPmInterface(String name)
	{
		if (SwingUtilities.isEventDispatchThread())
		{
			// Called from the side panel: give the keyboard back to the game so you can type right away
			java.awt.Canvas canvas = client.getCanvas();
			if (canvas != null)
			{
				canvas.requestFocusInWindow();
			}
		}
		clientThread.invoke(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN && !inputDialogOpen)
			{
				openPmBox(name);
			}
		});
	}

	/** Opens the game's PM box for a player, unless they are a friend who is offline. Client thread. */
	private void openPmBox(String name)
	{
		if (isOfflineFriend(name))
		{
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", name + " is offline.", null);
			return;
		}
		client.runScript(ScriptID.OPEN_PRIVATE_MESSAGE_INTERFACE, name);
	}

	/** Notes when each open tab's player went offline, so the tab can grey out once they've stayed away a while. */
	private void trackOfflineTabs()
	{
		long now = System.currentTimeMillis();
		for (Conversation c : getOpenTabs())
		{
			c.updateOnline(isOfflineFriend(c.getDisplayName()), now);
		}
	}

	private boolean isOfflineFriend(String name)
	{
		FriendContainer friends = client.getFriendContainer();
		Friend friend = friends != null ? friends.findByName(name) : null;
		return friend != null && friend.getWorld() == 0;
	}

	/** Called from the panel (EDT). */
	void openTab(String key)
	{
		windowShowFrom = 0;
		synchronized (this)
		{
			Conversation c = conversations.get(key);
			if (c != null)
			{
				if (!openTabs.contains(c))
				{
					openTabs.add(c);
				}
				activate(c);
			}
		}
		panelDirty = true;
	}

	// ------------------------------------------------------------------ emojis

	/** Panel (EDT): the text with emoji words as {@code <icon=..>} tags, or null if there are none to show. */
	@javax.annotation.Nullable
	String withEmojis(String text)
	{
		return emojis != null ? emojis.withEmojis(text) : null;
	}

	@Subscribe
	public void onPluginChanged(net.runelite.client.events.PluginChanged event)
	{
		if (emojis != null && Emojis.isEmojiPlugin(event.getPlugin()))
		{
			emojis.updateState();
		}
	}

	/** Panel (EDT): an icon kept from a chat command answer, or null. */
	@javax.annotation.Nullable
	java.awt.image.BufferedImage keptIcon(String name)
	{
		return iconStore != null ? iconStore.image(name) : null;
	}

	@javax.annotation.Nullable
	Color commandHighlightColor()
	{
		return config.commandHighlightColor();
	}

	boolean tabsShown()
	{
		return config.showTabs();
	}

	/** Called from the panel (EDT): open the tab and show the conversation, wherever the tabs are. */
	void openTabFromPanel(String key)
	{
		openTab(key);
		windowMinimized = false;
		noteWindowActivity();
		if (!isSplitWindow() && chatCollapsed)
		{
			clientThread.invoke(this::expandChatbox);
		}
		// Give the keyboard back to the game
		java.awt.Canvas canvas = client.getCanvas();
		if (canvas != null)
		{
			canvas.requestFocusInWindow();
		}
	}

	/** Called from the panel (EDT). */
	void closeTab(String key)
	{
		Conversation c;
		synchronized (this)
		{
			c = conversations.get(key);
		}
		if (c != null)
		{
			closeTab(c);
		}
		panelDirty = true;
	}

	/** Called from the panel (EDT). */
	void deleteConversation(String key)
	{
		clientThread.invoke(() ->
		{
			synchronized (this)
			{
				Conversation c = conversations.remove(key);
				if (c != null)
				{
					openTabs.remove(c);
					if (active == c)
					{
						active = null;
					}
				}
			}
			if (key.equals(panelSelectedKey))
			{
				panelSelectedKey = null;
			}
			rebuildAllMessages();
			panelDirty = true;
			if (historyStore != null && loadedAccount != -1)
			{
				long account = loadedAccount;
				executor.execute(() -> historyStore.deleteConversation(account, key));
			}
			saveNow();
		});
	}

	private static BufferedImage navIcon()
	{
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(220, 220, 220));
		g.fillRoundRect(1, 2, 14, 10, 5, 5);
		g.fillPolygon(new int[]{4, 8, 4}, new int[]{11, 11, 15}, 3);
		g.setColor(new Color(40, 40, 40));
		g.fillOval(4, 6, 2, 2);
		g.fillOval(7, 6, 2, 2);
		g.fillOval(10, 6, 2, 2);
		g.dispose();
		return img;
	}

	/**
	 * Adjusts native widgets right before each frame: hides split PMs, makes room above the chatbox for
	 * the tabs, and hides the chat lines while a conversation fills the chatbox.
	 */
	@Subscribe
	public void onBeforeRender(BeforeRender event)
	{
		renderer.setTabsLocked(tabsLocked());
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}

		// With the tabs off the chat is left exactly as the game shows it. The game's split lines hold no PMs
		// (they're filtered out), only its own messages, which sit right above the split window while that
		// is in its default place
		setHidden(InterfaceID.PmChat.CONTAINER, false);

		Widget chatArea = client.getWidget(InterfaceID.Chatbox.CHATAREA);
		boolean chatOpen = chatArea != null && !chatArea.isHidden();
		chatCollapsed = !chatOpen;
		if (chatOpen)
		{
			int view = client.getVarcIntValue(VarClientID.CHAT_VIEW);
			for (int i = 0; i < CHAT_FILTER_BUTTONS.length; i++)
			{
				if (chatViews[i] == view)
				{
					lastChatButton = i;
					break;
				}
			}
		}
		boolean tabsInChatbox = config.showTabs() && !isSplitWindow() && hasOpenTabs();

		// Move the broadcast/news box and split PMs up so the tabs don't cover them
		int shift = tabsInChatbox ? renderer.tabHeight() : 0;
		shift(InterfaceID.Chatbox.CHATCRM, tabsInChatbox ? crmShift(chatArea, shift) : 0);
		shift(InterfaceID.PmChat.CONTAINER, tabsInChatbox ? shift : splitLinesLift());
		splitShiftForChatbox = tabsInChatbox ? shift : -1;

		measureChatLayout();
		ChatLayout measured = chatLayout;
		if (measured != null && measured.isShadowed() != inputShadowed)
		{
			// The chatbox switched between opaque and transparent; the old measurements no longer apply
			chatLayout = null;
		}

		// When the game puts an interface in the chatbox (a "What would you like to make?" menu, an NPC dialogue,
		// a quantity box...), it hides its chat display. Close the conversation so the interface is usable.
		Widget chatDisplay = client.getWidget(InterfaceID.Chatbox.CHATDISPLAY);
		boolean gameInterfaceInChatbox = chatDisplay == null || chatDisplay.isSelfHidden();
		if (gameInterfaceInChatbox && tabsInChatbox)
		{
			synchronized (this)
			{
				if (active != null)
				{
					activate(null);
				}
			}
		}

		// Let the open conversation fill the chatbox. Step aside while an input dialog (e.g. the PM box) is open.
		// After switching between fixed/resizable or opaque/transparent, step aside for a few frames so the
		// game lays out its chat again; the conversation is then drawn fresh (like clicking the tab off and on)
		String layoutMode = client.isResized() + "|" + inputShadowed;
		if (!layoutMode.equals(lastLayoutMode))
		{
			if (lastLayoutMode != null)
			{
				layoutSettleFrames = 10;
			}
			lastLayoutMode = layoutMode;
		}
		boolean settling = layoutSettleFrames > 0;
		if (settling)
		{
			layoutSettleFrames--;
			// Measure the chat lines again once the game has laid them out for the new mode
			chatLayout = null;
		}
		conversationInChatbox = tabsInChatbox && chatOpen && !gameInterfaceInChatbox && getActive() != null && !inputDialogOpen
			&& !settling;
		// The chat lines make way for the conversation. The game's scrollbar stays (we move its thumb),
		// unless we have to fall back to drawing everything ourselves
		setHidden(InterfaceID.Chatbox.SCROLLAREA, conversationInChatbox);
		setHidden(InterfaceID.Chatbox.CHATSCROLLBAR, conversationInChatbox && chatLayout == null);

		// Replace "Name: Press Enter to Chat..." with "Name: Press Tab to chat", but never hide text being typed
		Widget input = client.getWidget(InterfaceID.Chatbox.INPUT);
		boolean idleInput = input != null && input.getText() != null && input.getText().contains(PRESS_ENTER);
		if (idleInput)
		{
			readInputStyle(input);
		}
		inputReplaced = conversationInChatbox && idleInput;
		setHidden(InterfaceID.Chatbox.INPUT, inputReplaced);

		// Let the game draw the conversation with its own font, exactly like its chat lines
		Conversation shown = getActive();
		if (conversationInChatbox && shown != null)
		{
			conversationDrawnByGame = chatWidgets.update(shown, java.util.Collections.emptyList(), allVersion, chatLayout,
				getScrollOffset(), inputShadowed, inputReplaced);
			if (conversationDrawnByGame)
			{
				clampScroll(chatWidgets.getMaxScroll());
				placeScrollbar();
			}
		}
		else
		{
			conversationDrawnByGame = false;
			chatWidgets.hide();
		}
	}

	private void placeScrollbar()
	{
		chatWidgets.updateScrollbar(getScrollOffset(), chatWidgets.getMaxScroll(),
			chatWidgets.getVisibleLines(), chatWidgets.getTotalLines());
	}

	/** True while the game builds its split chat lines (the same message filter runs for the chatbox too). */
	private boolean buildingSplitLines;

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event)
	{
		if (event.getScriptId() == SPLIT_CHAT_BUILDER)
		{
			buildingSplitLines = true;
		}
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		if (event.getScriptId() == SPLIT_CHAT_BUILDER)
		{
			buildingSplitLines = false;
		}
		// The game redraws its chat scrollbar for the normal chat when the chat updates or is scrolled.
		// Put the thumb straight back so it doesn't flicker between the two positions.
		int id = event.getScriptId();
		if (id == SPLIT_CHAT_BUILDER && splitShiftForChatbox < 0 && client.getGameState() == GameState.LOGGED_IN)
		{
			// The game just rebuilt its split lines (a new message, a line timing out, ...): place them again
			// right away, or they show in their usual place for a frame
			shift(InterfaceID.PmChat.CONTAINER, splitLinesLift());
		}
		if (conversationDrawnByGame && (id == ScriptID.UPDATE_SCROLLBAR || id == ScriptID.BUILD_CHATBOX))
		{
			placeScrollbar();
		}
	}

	// ------------------------------------------------------------------ widget helpers (client thread)

	private void measureChatLayout()
	{
		Widget scroll = client.getWidget(InterfaceID.Chatbox.SCROLLAREA);
		if (scroll == null || scroll.isHidden() || hiddenByUs.contains(InterfaceID.Chatbox.SCROLLAREA))
		{
			return;
		}

		// A chat line can be several text widgets side by side (name, then message), so the left edge is
		// the leftmost one and the line width runs to the rightmost edge
		int minHeight = Integer.MAX_VALUE;
		int maxBottom = -1;
		int minX = Integer.MAX_VALUE;
		int maxRight = 0;
		Widget sample = null;
		for (Widget[] group : new Widget[][]{scroll.getStaticChildren(), scroll.getDynamicChildren()})
		{
			if (group == null)
			{
				continue;
			}
			for (Widget line : group)
			{
				if (line == null || line.isHidden() || line.getHeight() <= 0 || line.getWidth() <= 0
					|| line.getText() == null || line.getText().isEmpty())
				{
					continue;
				}
				if (line.getHeight() < minHeight)
				{
					sample = line;
				}
				minHeight = Math.min(minHeight, line.getHeight());
				minX = Math.min(minX, line.getRelativeX());
				maxRight = Math.max(maxRight, line.getRelativeX() + line.getWidth());
				maxBottom = Math.max(maxBottom, line.getRelativeY() + line.getHeight());
			}
		}
		if (sample == null || maxBottom < 0 || minHeight > 30 || minX > scroll.getWidth() / 3)
		{
			return;
		}

		int contentHeight = Math.max(scroll.getScrollHeight(), scroll.getHeight());
		int bottomGap = Math.max(0, Math.min(20, contentHeight - maxBottom));
		int width = Math.min(maxRight, scroll.getWidth()) - minX;
		chatLayout = new ChatLayout(minX, width, minHeight, bottomGap,
			sample.getFontId(), sample.getXTextAlignment(), sample.getYTextAlignment(), sample.getTextShadowed());
	}

	private void setHidden(int widgetId, boolean hide)
	{
		Widget w = client.getWidget(widgetId);
		if (w == null)
		{
			hiddenByUs.remove(widgetId);
			return;
		}

		if (hide)
		{
			if (!w.isHidden())
			{
				w.setHidden(true);
				hiddenByUs.add(widgetId);
			}
		}
		else if (hiddenByUs.remove(widgetId))
		{
			// Only ever show again what we hid ourselves
			w.setHidden(false);
		}
	}

	/** The game's script that builds its split private chat lines (the update countdown, notifications, PMs). */
	private static final int SPLIT_CHAT_BUILDER = 89;
	/** The split lines' shift for the tabs above the chatbox, or -1 while they follow the split window. */
	private int splitShiftForChatbox = -1;
	/** The last lift worked out, kept while the game has no split lines to measure. */
	private int lastSplitLift;

	/** How far to move the game's split lines up so they sit above the split window, or 0 to leave them. */
	private int splitLinesLift()
	{
		Widget container = client.getWidget(InterfaceID.PmChat.CONTAINER);
		if (container == null || !config.showTabs() || !isSplitWindow())
		{
			lastSplitLift = 0;
			return 0;
		}
		// Right above the split window in its default place, otherwise right above the chatbox (the game
		// leaves room for several lines there, so a single line would float well above it)
		int target = windowOverlay.defaultPlaceTop();
		if (target < 0)
		{
			Widget chat = client.getWidget(InterfaceID.Chatbox.CHATAREA);
			if (chat == null || chat.isHidden())
			{
				chat = client.getWidget(InterfaceID.Chatbox.CONTROLS);
			}
			if (chat == null || chat.isHidden())
			{
				lastSplitLift = 0;
				return 0;
			}
			target = chat.getCanvasLocation().getY();
		}
		int bottom = -1;
		for (Widget[] kids : new Widget[][]{container.getDynamicChildren(), container.getStaticChildren()})
		{
			if (kids == null)
			{
				continue;
			}
			for (Widget c : kids)
			{
				if (c != null && !c.isSelfHidden() && c.getHeight() > 0 && c.getWidth() > 0
					&& (c.getType() != net.runelite.api.widgets.WidgetType.TEXT
						|| (c.getText() != null && !c.getText().isEmpty())))
				{
					bottom = Math.max(bottom, c.getRelativeY() + c.getHeight());
				}
			}
		}
		if (bottom < 0)
		{
			// No lines right now: stay where we were, so a line that appears later in this frame is already
			// in its place
			return lastSplitLift;
		}
		// Where the lines end without our shift. Measured from the parent, which doesn't move: the container's
		// own place on screen is only updated when it's drawn, so it lags behind a shift
		int[] state = shifted.get(InterfaceID.PmChat.CONTAINER);
		int baseY = state != null ? state[1] : container.getRelativeY();
		Widget parent = container.getParent();
		int parentY = parent != null ? parent.getCanvasLocation().getY() : 0;
		int linesBottom = parentY + baseY + bottom;
		lastSplitLift = linesBottom - (target - 2);
		return lastSplitLift;
	}

	private void shift(int widgetId, int amount)
	{
		Widget w = client.getWidget(widgetId);
		if (w == null)
		{
			shifted.remove(widgetId);
			return;
		}

		int[] state = shifted.get(widgetId);
		if (amount == 0)
		{
			if (state != null)
			{
				shifted.remove(widgetId);
				w.setForcedPosition(-1, -1);
				w.revalidate();
			}
			return;
		}

		Widget parent = w.getParent();
		int pw = parent != null ? parent.getWidth() : 0;
		int ph = parent != null ? parent.getHeight() : 0;
		if (state == null || state[2] != pw || state[3] != ph || state[4] != w.getHeight())
		{
			// Measure where the game wants the widget, then move it up from there
			w.setForcedPosition(-1, -1);
			w.revalidate();
			state = new int[]{w.getRelativeX(), w.getRelativeY(), pw, ph, w.getHeight(), Integer.MIN_VALUE};
			shifted.put(widgetId, state);
		}

		w.setForcedPosition(state[0], state[1] - amount);
		if (state[5] != amount)
		{
			state[5] = amount;
			w.revalidate();
		}
		// The forced place only takes effect at the next layout; set it now so this frame draws it there
		w.setRelativeX(state[0]);
		w.setRelativeY(state[1] - amount);
	}

	/**
	 * How far to move the broadcast/news box up so it sits just above the tabs. In fixed mode the box is
	 * drawn over the top of the chatbox, in resizable mode just above it, so measure where its content is.
	 */
	private int crmShift(@javax.annotation.Nullable Widget chatArea, int tabHeight)
	{
		Widget crm = client.getWidget(InterfaceID.Chatbox.CHATCRM);
		if (crm == null || chatArea == null || chatArea.isHidden())
		{
			return tabHeight;
		}
		int[] state = shifted.get(InterfaceID.Chatbox.CHATCRM);
		int applied = state != null && state[5] != Integer.MIN_VALUE ? state[5] : 0;
		int top = crm.getCanvasLocation().getY() + applied;
		int bottom = contentBottom(crm, crm.getCanvasLocation().getY(), 0);
		if (bottom <= 0)
		{
			return tabHeight;
		}
		int tabTop = chatArea.getCanvasLocation().getY() - tabHeight;
		return Math.max(tabHeight, top + bottom - tabTop);
	}

	/** The lowest bottom edge of the visible content in a widget, relative to {@code originY}, or 0. */
	private static int contentBottom(Widget w, int originY, int depth)
	{
		int bottom = 0;
		if (depth > 6)
		{
			return 0;
		}
		for (Widget[] children : new Widget[][]{w.getStaticChildren(), w.getDynamicChildren(), w.getNestedChildren()})
		{
			if (children == null)
			{
				continue;
			}
			for (Widget c : children)
			{
				if (c == null || c.isHidden() || c.getWidth() <= 0 || c.getHeight() <= 0)
				{
					continue;
				}
				if (c.getType() == net.runelite.api.widgets.WidgetType.LAYER)
				{
					bottom = Math.max(bottom, contentBottom(c, originY, depth + 1));
				}
				else
				{
					bottom = Math.max(bottom, c.getCanvasLocation().getY() + c.getHeight() - originY);
				}
			}
		}
		return bottom;
	}

	private void restoreWidgets()
	{
		chatWidgets.reset();
		conversationDrawnByGame = false;
		for (int id : new ArrayList<>(hiddenByUs))
		{
			setHidden(id, false);
		}
		for (int id : new ArrayList<>(shifted.keySet()))
		{
			shift(id, 0);
		}
		conversationInChatbox = false;
		inputReplaced = false;
	}

	private void readInputStyle(Widget input)
	{
		// The input line shows your own chat icon (ironman, leagues, ...) in front of your name
		String inputText = input.getText();
		int colon = inputText.indexOf(':');
		renderer.setOwnIcon(chatIcon(colon >= 0 ? inputText.substring(0, colon) : inputText));

		Color base = new Color(input.getTextColor());
		inputNameColor = base;
		inputHintColor = base;
		inputShadowed = input.getTextShadowed();

		// The hint part is usually wrapped in a <col=rrggbb> tag
		String text = input.getText();
		int col = text.indexOf("<col=");
		if (col >= 0 && col + 11 <= text.length())
		{
			try
			{
				inputHintColor = new Color(Integer.parseInt(text.substring(col + 5, col + 11), 16));
			}
			catch (NumberFormatException ignored)
			{
				// keep the base colour
			}
		}
	}

	// ------------------------------------------------------------------ state

	/** The game's "Split friends private chat" setting, as last read on the client thread. */
	private volatile boolean gameSplitChat;

	/** Whether the tabs are in the split window: follows the game's "Split friends private chat" setting. */
	boolean isSplitWindow()
	{
		return gameSplitChat;
	}

	@Subscribe
	public void onVarbitChanged(net.runelite.api.events.VarbitChanged event)
	{
		if (event.getVarpId() == net.runelite.api.gameval.VarPlayerID.OPTION_PM)
		{
			readGameSplitChat();
		}
	}

	/** Client thread. */
	private void readGameSplitChat()
	{
		boolean split = client.getVarpValue(net.runelite.api.gameval.VarPlayerID.OPTION_PM) == 1;
		if (split != gameSplitChat)
		{
			gameSplitChat = split;
			// Switching places: let the chat lay itself out again
			chatLayout = null;
			panelDirty = true;
		}
	}

	private synchronized void addMessage(String name, PmMessage message)
	{
		Conversation conversation = getOrCreate(name);
		// The faded split window comes back for a message it shows: one in the open conversation, one you send
		// (that opens its tab), or any message on the "All" tab. Another player's message only makes their tab
		// flash, so the window doesn't come back showing a conversation that has nothing new.
		boolean shownInWindow = message.isOutgoing() || conversation == active
			|| (active == null && config.windowAllTab());
		if (shownInWindow)
		{
			if (windowFading())
			{
				// Coming back from a fade: show just this and later messages, like the game's split chat
				windowShowFrom = message.getTimestamp();
			}
			noteWindowActivity();
		}
		conversation.add(message, MEMORY_MESSAGES);
		conversation.setLastActivity(System.currentTimeMillis());

		if (!openTabs.contains(conversation) && (message.isOutgoing() || config.openOnIncoming()))
		{
			openTabs.add(conversation);
			orderTabs();
		}

		if (message.isOutgoing() && conversation != active)
		{
			// Always show the tab of the player you just messaged
			activate(conversation);
		}
		if (message.isOutgoing() && isSplitWindow() && config.openWindowOnSend())
		{
			// ...and open the minimized PM window to show it
			windowMinimized = false;
			noteWindowActivity();
		}

		if (conversation == active)
		{
			scrollOffset = 0;
		}
		// The open tab only counts as read while its conversation is actually on screen: not while the
		// PM window is minimized or the chatbox is closed
		if (!message.isOutgoing() && !isShowing(conversation))
		{
			conversation.setUnread(conversation.getUnread() + 1);
			notifier.notify(config.notifyOnPm(), "PM from " + conversation.getDisplayName() + ": " + message.getText());
		}
	}

	// ------------------------------------------------------------------ pinned tabs

	/** Display names of the pinned players (this account's), kept first and opened at login. */
	private final List<String> pinned = new java.util.concurrent.CopyOnWriteArrayList<>();

	private static final String PINNED_KEY = "pinnedTabs";

	boolean isPinned(Conversation c)
	{
		String key = Text.standardize(c.getDisplayName());
		for (String name : pinned)
		{
			if (Text.standardize(name).equals(key))
			{
				return true;
			}
		}
		return false;
	}

	private void loadPinned()
	{
		pinned.clear();
		String saved = configManager.getRSProfileConfiguration(TabbedPmsConfig.GROUP, PINNED_KEY);
		if (saved != null)
		{
			for (String name : saved.split(","))
			{
				if (!name.trim().isEmpty())
				{
					pinned.add(name.trim());
				}
			}
		}
	}

	private void savePinned()
	{
		if (pinned.isEmpty())
		{
			configManager.unsetRSProfileConfiguration(TabbedPmsConfig.GROUP, PINNED_KEY);
		}
		else
		{
			configManager.setRSProfileConfiguration(TabbedPmsConfig.GROUP, PINNED_KEY, String.join(",", pinned));
		}
	}

	/** Pinned players' tabs are open from the start. */
	private synchronized void openPinnedTabs()
	{
		for (String name : pinned)
		{
			Conversation c = getOrCreate(name);
			if (!openTabs.contains(c))
			{
				openTabs.add(c);
			}
		}
		orderTabs();
		panelDirty = true;
	}

	private synchronized void togglePin(Conversation c)
	{
		if (isPinned(c))
		{
			String key = Text.standardize(c.getDisplayName());
			pinned.removeIf(name -> Text.standardize(name).equals(key));
		}
		else
		{
			pinned.add(c.getDisplayName());
		}
		savePinned();
		orderTabs();
	}

	/** Pinned tabs first, otherwise in the order they are. */
	private synchronized void orderTabs()
	{
		List<Conversation> first = new ArrayList<>();
		List<Conversation> rest = new ArrayList<>();
		for (Conversation c : openTabs)
		{
			c.setPinned(isPinned(c));
			(c.isPinned() ? first : rest).add(c);
		}
		openTabs.clear();
		openTabs.addAll(first);
		openTabs.addAll(rest);
	}

	/** Moves a dragged tab to where another tab is, within the pinned or the unpinned ones. */
	private synchronized void moveTab(Conversation dragged, Conversation onto)
	{
		int from = openTabs.indexOf(dragged);
		int to = openTabs.indexOf(onto);
		if (from < 0 || to < 0 || from == to || isPinned(dragged) != isPinned(onto))
		{
			return;
		}
		openTabs.remove(from);
		openTabs.add(to, dragged);
	}

	/** Closes tabs nobody has used for a while (the "Close idle tabs after" setting). Client thread. */
	private void closeIdleTabs()
	{
		int minutes = config.closeInactiveTabs();
		if (minutes <= 0)
		{
			return;
		}
		long cutoff = System.currentTimeMillis() - minutes * 60_000L;
		for (Conversation c : getOpenTabs())
		{
			if (c != getActive() && c.getUnread() == 0 && !isPinned(c) && c.getLastActivity() < cutoff)
			{
				closeTab(c);
			}
		}
	}

	/** Whether this conversation is on screen right now. */
	private synchronized boolean isShowing(Conversation conversation)
	{
		if (conversation != active || !config.showTabs())
		{
			return false;
		}
		return isSplitWindow() ? !windowMinimized : conversationInChatbox;
	}

	/** Once the open conversation is on screen again, what it shows has been read. */
	private void markShownRead()
	{
		Conversation shown;
		synchronized (this)
		{
			shown = active;
		}
		if (shown != null && shown.getUnread() > 0 && isShowing(shown))
		{
			shown.setUnread(0);
			panelDirty = true;
		}
	}

	private Conversation getOrCreate(String name)
	{
		Conversation conversation = conversations.computeIfAbsent(Text.standardize(name), k -> new Conversation(name));
		// Keep the latest spelling/casing of the name
		conversation.setDisplayName(name);
		return conversation;
	}

	private synchronized void openAndActivate(String name)
	{
		Conversation conversation = getOrCreate(name);
		if (!openTabs.contains(conversation))
		{
			openTabs.add(conversation);
		}
		activate(conversation);
	}

	/** When something last happened in the split window: a PM, a tab switch, a reply being typed or the mouse on it. */
	private volatile long windowActivityAt = System.currentTimeMillis();

	void noteWindowActivity()
	{
		windowActivityAt = System.currentTimeMillis();
	}

	/**
	 * How visible the split window's messages are, from 1 (shown) to 0 (faded out), with "Fade messages" on.
	 * Called while drawing, on the client thread.
	 */
	/** Messages older than this are left out of the split window after a fade; 0 shows everything. */
	private volatile long windowShowFrom;

	long windowShowFrom()
	{
		return config.fadeMessages() && config.fadeReveal() == FadeReveal.NEW_MESSAGES ? windowShowFrom : 0;
	}

	/** Show the whole conversation again, e.g. after scrolling up or opening a tab. */
	void showWholeWindowHistory()
	{
		windowShowFrom = 0;
	}

	/** Whether the split window's messages have started to fade (or are gone). */
	private boolean windowFading()
	{
		return config.fadeMessages()
			&& System.currentTimeMillis() - windowActivityAt > config.fadeDelay() * 1000L;
	}

	float windowMessageAlpha()
	{
		if (!config.fadeMessages())
		{
			return 1f;
		}
		// Keep them shown while typing a PM
		if (client.getVarcIntValue(VarClientID.MESLAYERMODE) == net.runelite.api.vars.InputType.PRIVATE_MESSAGE.getType())
		{
			noteWindowActivity();
			return 1f;
		}
		long idle = System.currentTimeMillis() - windowActivityAt - config.fadeDelay() * 1000L;
		if (idle <= 0)
		{
			return 1f;
		}
		long duration = config.fadeDuration() * 1000L;
		return duration <= 0 ? 0f : Math.max(0f, 1f - (float) idle / duration);
	}

	private void activate(Conversation conversation)
	{
		noteWindowActivity();
		if (conversation != null)
		{
			conversation.setLastActivity(System.currentTimeMillis());
		}
		panelDirty = true;
		active = conversation;
		activeSelectedAt = System.nanoTime();
		scrollOffset = 0;
		if (conversation != null)
		{
			conversation.setUnread(0);
		}
	}

	private synchronized void clickTab(Conversation conversation)
	{
		windowShowFrom = 0;
		if (isSplitWindow())
		{
			// In the PM window, clicking the open tab minimizes the window to just its tabs
			if (windowMinimized)
			{
				windowMinimized = false;
				noteWindowActivity();
				activate(conversation);
			}
			else if (conversation == active)
			{
				windowMinimized = true;
			}
			else
			{
				activate(conversation);
			}
		}
		else if (conversation == null)
		{
			activate(null);
		}
		else if (chatCollapsed)
		{
			// The chatbox is minimized: open it and show the conversation
			activate(conversation);
			clientThread.invoke(this::expandChatbox);
		}
		else
		{
			// Clicking the open tab again goes back to the normal chat
			activate(active == conversation ? null : conversation);
		}
	}

	private String lastLayoutMode;
	private int layoutSettleFrames;

	/** Whether the game's chatbox is minimized (written on the client thread). */
	private volatile boolean chatCollapsed;
	/** The native chat tab that was showing last, used when opening a minimized chatbox. */
	private int lastChatButton;

	/** Opens a minimized chatbox the same way clicking its last chat tab button does. Client thread. */
	private void expandChatbox()
	{
		Widget chatArea = client.getWidget(InterfaceID.Chatbox.CHATAREA);
		if (chatArea != null && !chatArea.isHidden())
		{
			return;
		}
		Widget button = client.getWidget(CHAT_FILTER_BUTTONS[lastChatButton]);
		Object[] onOp = button != null ? button.getOnOpListener() : null;
		if (onOp == null)
		{
			return;
		}
		client.createScriptEventBuilder(onOp)
			.setSource(button)
			.setOp(1)
			.build()
			.run();
	}

	private synchronized void closeTab(Conversation conversation)
	{
		panelDirty = true;
		openTabs.remove(conversation);
		conversation.setUnread(0);
		if (active == conversation)
		{
			active = null;
		}
	}

	synchronized List<Conversation> getOpenTabs()
	{
		return new ArrayList<>(openTabs);
	}

	private synchronized boolean hasOpenTabs()
	{
		return !openTabs.isEmpty();
	}

	synchronized Conversation getActive()
	{
		// With the tabs turned off no conversation is shown, so Tab only replies to the panel's pick
		return config.showTabs() ? active : null;
	}

	synchronized int getScrollOffset()
	{
		return scrollOffset;
	}

	synchronized void scrollBy(int lines)
	{
		scrollOffset = Math.max(0, scrollOffset + lines);
	}

	synchronized void setScroll(int offset)
	{
		scrollOffset = Math.max(0, offset);
	}

	synchronized void clampScroll(int max)
	{
		scrollOffset = Math.max(0, Math.min(scrollOffset, max));
	}

	/** Only call on the client thread. */
	List<PmMessage> getAllMessages()
	{
		return new ArrayList<>(allMessages);
	}

	// ------------------------------------------------------------------ input

	private TabSurface[] surfaces()
	{
		return new TabSurface[]{chatboxOverlay, windowOverlay};
	}

	/** A tab pressed with the left button, to click it on release or drag it to another place. */
	private TabHit pressedTab;
	private Point pressedAt;
	private boolean draggingTab;

	/** @return true while a pressed tab is being dragged */
	private boolean dragTab(Point p)
	{
		TabHit pressed = pressedTab;
		if (pressed == null)
		{
			return false;
		}
		if (!draggingTab && pressedAt.distance(p) < 6)
		{
			return true;
		}
		draggingTab = true;
		Conversation dragged = pressed.getConversation();
		TabHit over = tabAt(p);
		if (dragged != null && over != null && over.getArrow() == 0 && over.getConversation() != null
			&& over.getConversation() != dragged)
		{
			moveTab(dragged, over.getConversation());
		}
		return true;
	}

	/** @return true if the release ended a press on a tab (clicking it, unless it was dragged) */
	private boolean releaseTab(MouseEvent e)
	{
		TabHit pressed = pressedTab;
		if (pressed == null || !SwingUtilities.isLeftMouseButton(e))
		{
			return false;
		}
		pressedTab = null;
		if (!draggingTab)
		{
			clickTab(pressed.getConversation());
		}
		draggingTab = false;
		return true;
	}

	private MouseEvent handleMousePress(MouseEvent e)
	{
		if (client.isMenuOpen())
		{
			// A right-click menu is open: the click picks an option in it, so let the game have it
			return e;
		}
		if (e.isAltDown())
		{
			// Alt is used to move and resize overlays
			return e;
		}

		Point p = e.getPoint();
		if (SwingUtilities.isLeftMouseButton(e) && chatboxOverlay.scrollbarPress(p))
		{
			e.consume();
			return e;
		}
		for (TabSurface surface : surfaces())
		{
			for (TabHit hit : surface.getTabHits())
			{
				if (!hit.getTab().contains(p))
				{
					continue;
				}

				if (hit.getArrow() == TabHit.LOCK)
				{
					if (SwingUtilities.isLeftMouseButton(e))
					{
						toggleLock();
					}
					e.consume();
					return e;
				}
				if (tabsLocked())
				{
					// Locked: the click goes to the game, as if the tab or arrow wasn't there
					return e;
				}
				if (hit.getArrow() != 0)
				{
					if (SwingUtilities.isLeftMouseButton(e))
					{
						surface.scrollTabs(hit.getArrow());
					}
					e.consume();
					return e;
				}

				Conversation c = hit.getConversation();
				if (SwingUtilities.isRightMouseButton(e))
				{
					// Let the game open its menu; onMenuOpened fills it with our options
					return e;
				}
				if (c != null && (SwingUtilities.isMiddleMouseButton(e) || (hit.getClose() != null && hit.getClose().contains(p))))
				{
					closeTab(c);
				}
				else if (SwingUtilities.isLeftMouseButton(e))
				{
					// Clicked when the button is let go, unless the tab is dragged somewhere else first
					pressedTab = hit;
					pressedAt = p;
					draggingTab = false;
				}
				e.consume();
				return e;
			}
		}
		return consumeIfOverUs(e);
	}

	private MouseEvent consumeIfOverUs(MouseEvent e)
	{
		if (client.isMenuOpen())
		{
			return e;
		}
		TabHit under = tabAt(e.getPoint());
		boolean onTab = under != null && under.getArrow() != TabHit.LOCK;
		if (e.isAltDown() || (onTab && tabsLocked())
			|| (SwingUtilities.isRightMouseButton(e) && onTab && under.getConversation() != null)
			// Clicks on the conversation are the game's: its name menu, and with a transparent click-through
			// chatbox, walking. That holds also when we have to draw the conversation ourselves
			|| chatboxOverlay.isOverHistory(e.getPoint()))
		{
			return e;
		}
		for (TabSurface surface : surfaces())
		{
			if (surface.isOverUs(e.getPoint()))
			{
				e.consume();
				break;
			}
		}
		return e;
	}

	private MouseWheelEvent handleWheel(MouseWheelEvent e)
	{
		for (TabSurface surface : surfaces())
		{
			if (surface.isOverHistory(e.getPoint()))
			{
				synchronized (this)
				{
					// Scrolling down (positive rotation) moves towards the newest messages
					scrollOffset = Math.max(0, scrollOffset - e.getWheelRotation() * SCROLL_STEP);
					if (e.getWheelRotation() < 0)
					{
						// Scrolling up brings back the history left out after a fade
						windowShowFrom = 0;
					}
				}
				e.consume();
				break;
			}
		}
		return e;
	}

	@Override
	public void keyTyped(KeyEvent e)
	{
		if (swallowTab && e.getKeyChar() == '\t')
		{
			e.consume();
		}
	}

	@Override
	public void keyPressed(KeyEvent e)
	{
		if (e.getKeyCode() != KeyEvent.VK_TAB || e.isShiftDown() || e.isControlDown() || e.isAltDown())
		{
			return;
		}

		swallowTab = false;
		if (!config.tabReply() || inputDialogOpen || client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}

		// Reply to whoever was picked last: an open tab above the chat, or a conversation in the panel
		Conversation conversation = getActive();
		String panelName = panelVisible ? panelReplyName : null;
		String name;
		if (conversation != null && (panelName == null || activeSelectedAt >= panelSelectedAt))
		{
			name = conversation.getDisplayName();
		}
		else
		{
			name = panelName;
		}
		if (name == null)
		{
			return;
		}

		swallowTab = true;
		e.consume();

		clientThread.invoke(() -> openPmBox(name));
	}

	@Override
	public void keyReleased(KeyEvent e)
	{
		if (swallowTab && e.getKeyCode() == KeyEvent.VK_TAB)
		{
			swallowTab = false;
			e.consume();
		}
	}

	// ------------------------------------------------------------------ helpers

	private static String cleanName(String raw)
	{
		if (raw == null)
		{
			return "";
		}
		String name = Text.removeTags(raw);
		// Menu targets can carry a combat level, e.g. "Mia  (level-90)"
		int level = name.indexOf("(level-");
		if (level >= 0)
		{
			name = name.substring(0, level);
		}
		return Text.toJagexName(name).trim();
	}

	private static final java.util.regex.Pattern IMG_TAG = java.util.regex.Pattern.compile("<img=(\\d+)>");

	/** The chat icon index in a name like "<img=2>Name", or -1. */
	private static int chatIcon(String raw)
	{
		if (raw == null)
		{
			return -1;
		}
		java.util.regex.Matcher m = IMG_TAG.matcher(raw);
		return m.find() ? Integer.parseInt(m.group(1)) : -1;
	}

	/** Client thread. */
	private int iconOf(String name)
	{
		Conversation c;
		synchronized (this)
		{
			c = conversations.get(Text.standardize(name));
		}
		return c != null ? c.getIcon() : -1;
	}

	/**
	 * Remembers a player's chat icon. A received message always shows the sender's current icon, so
	 * no icon there means none; for sent messages only an icon that is there is trusted.
	 */
	private void updateIcon(String name, int icon, boolean definitive)
	{
		if (icon < 0 && !definitive)
		{
			return;
		}
		Conversation c;
		synchronized (this)
		{
			c = conversations.get(Text.standardize(name));
		}
		if (c != null && c.setIcon(icon))
		{
			allVersion++;
			scheduleSave();
		}
	}

	private static final long COMMAND_WAIT_MS = 10_000;

	@lombok.AllArgsConstructor
	private static class PendingCommand
	{
		final String name;
		PmMessage message;
		final net.runelite.api.MessageNode node;
		final String originalValue;
		final long deadline;
	}

	private final List<PendingCommand> pendingCommands = new ArrayList<>();

	/**
	 * Picks up answers RuneLite's chat commands (!kc, !lvl, ...) write into the message after it arrived,
	 * so the tab shows the same as the normal chat. Client thread.
	 *
	 * @param flush save every waiting message now, answered or not
	 */
	private void checkPendingCommands(boolean flush)
	{
		if (pendingCommands.isEmpty())
		{
			return;
		}
		long now = System.currentTimeMillis();
		for (java.util.Iterator<PendingCommand> it = pendingCommands.iterator(); it.hasNext(); )
		{
			PendingCommand p = it.next();
			String value = p.node.getValue();
			String formatted = p.node.getRuneLiteFormatMessage();
			String answer = null;
			if (value != null && !value.equals(p.originalValue))
			{
				answer = value;
			}
			else if (formatted != null && !formatted.isEmpty())
			{
				answer = formatted;
			}

			if (answer != null)
			{
				String text = Text.removeTags(answer).replace("<lt>", "<").replace("<gt>", ">");
				if (!text.isEmpty() && !text.equals(p.message.getText()))
				{
					// Keep the colours the chat shows (e.g. the boss name and kill count highlighted)
					// and the item icons some plugins add (e.g. RuneProfile)
					String rich = answer.contains("<col") || answer.contains("<img=") ? answer : null;
					if (rich != null && iconStore != null)
					{
						// Keep the icons, so the saved message shows them in later sessions too
						rich = iconStore.keep(rich);
					}
					PmMessage updated = new PmMessage(p.message.getTimestamp(), p.message.isOutgoing(), p.message.getPartner(), text, rich);
					replaceMessage(p.name, p.message, updated);
					p.message = updated;
				}
			}

			if (answer != null || flush || now >= p.deadline)
			{
				persist(p.name, p.message);
				it.remove();
			}
		}
	}

	private void replaceMessage(String name, PmMessage old, PmMessage updated)
	{
		List<PmMessage> list = new ArrayList<>(allMessages);
		int i = list.lastIndexOf(old);
		if (i >= 0)
		{
			list.set(i, updated);
			allMessages.clear();
			allMessages.addAll(list);
			allVersion++;
		}
		synchronized (this)
		{
			Conversation c = conversations.get(Text.standardize(name));
			if (c != null)
			{
				c.replace(old, updated);
			}
		}
		panelDirty = true;
	}

	static String cleanMessage(String raw)
	{
		if (raw == null)
		{
			return "";
		}
		return Text.removeFormattingTags(raw)
			.replace("<lt>", "<")
			.replace("<gt>", ">");
	}
}
