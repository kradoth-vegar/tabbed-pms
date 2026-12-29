package com.tabbedpms;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.IconTextField;

/**
 * Side panel in the style of a messaging app: a searchable list of conversations, and a view of one
 * conversation. Everything here runs on the Swing EDT.
 */
class TabbedPmsPanel extends PluginPanel
{
	private static final Color ONLINE = new Color(60, 200, 90);
	private static final Color OFFLINE = new Color(120, 120, 120);
	private static final Color ACCENT = new Color(88, 132, 240);
	private static final Color MY_BUBBLE = new Color(60, 90, 160);
	private static final Color THEIR_BUBBLE = ColorScheme.DARKER_GRAY_COLOR;
	private static final int BUBBLE_WIDTH = 150;

	private final TabbedPmsPlugin plugin;

	private final JPanel listControls = new JPanel();
	private final JLabel ownNameLabel = new JLabel(" ");
	private final JLabel ownWorldLabel = new JLabel(" ");
	private final IconTextField search = new IconTextField();
	/** Search inside the open conversation, across all its saved history. */
	private final IconTextField chatSearch = new IconTextField();
	/** What the open conversation is filtered by, or "" to show it normally. */
	private String chatQuery = "";
	private final javax.swing.Timer chatSearchTimer = new javax.swing.Timer(300, e -> runChatSearch());
	private final JLabel countLabel = new JLabel();
	private final JPanel listPanel = new JPanel();
	private final JScrollPane listScroll;

	private final CardLayout cards = new CardLayout();
	private final JPanel center = new JPanel(cards);

	private final JLabel chatName = new JLabel();
	private final JLabel chatWorld = new JLabel();
	private static final String REPLY_TEXT = "Reply (Tab)";
	private final JButton openTabButton = new JButton("Open tab");
	private final JPanel replyBox = new JPanel();
	private final JButton reply = new JButton();
	private final JPanel messagesPanel = new JPanel();
	private final JScrollPane messagesScroll;

	private final JButton loadOlder = new JButton("Load older messages");
	/** Older messages fetched from disk for the conversation being shown, oldest first. */
	private List<PmMessage> olderMessages = new java.util.ArrayList<>();
	private boolean loadingOlder;
	private boolean olderExhausted;
	/** Conversations whose saved history matches the search text. */
	private java.util.Set<String> searchHits = java.util.Collections.emptySet();
	private String searchedFor = "";

	private PanelState state;
	private List<PanelState.Summary> shownList = Collections.emptyList();
	private boolean shownLoggedIn = true;
	private String shownChatKey;
	private int shownChatSize = -1;
	private long shownChatLast;

	TabbedPmsPanel(TabbedPmsPlugin plugin)
	{
		super(false);
		this.plugin = plugin;

		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		setBorder(new EmptyBorder(BORDER_OFFSET, BORDER_OFFSET, BORDER_OFFSET, BORDER_OFFSET));

		// ---- header
		JPanel top = new JPanel();
		top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
		top.setOpaque(false);

		JPanel profile = new JPanel(new GridBagLayout());
		profile.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		profile.setBorder(new EmptyBorder(10, 8, 10, 8));
		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0;
		c.gridy = 0;
		JLabel title = new JLabel("Tabbed Private Messages");
		title.setFont(FontManager.getRunescapeBoldFont().deriveFont(20f));
		title.setForeground(Color.WHITE);
		profile.add(title, c);
		c.gridy++;
		c.insets = new Insets(6, 0, 0, 0);
		ownNameLabel.setFont(FontManager.getRunescapeBoldFont());
		ownNameLabel.setForeground(Color.WHITE);
		profile.add(ownNameLabel, c);
		c.gridy++;
		c.insets = new Insets(0, 0, 0, 0);
		ownWorldLabel.setFont(FontManager.getRunescapeSmallFont());
		ownWorldLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		profile.add(ownWorldLabel, c);
		profile.setAlignmentX(Component.LEFT_ALIGNMENT);
		profile.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90));
		top.add(profile);
		top.add(Box.createVerticalStrut(8));

		// Search, New message and the list header only belong to the conversation list
		listControls.setLayout(new BoxLayout(listControls, BoxLayout.Y_AXIS));
		listControls.setOpaque(false);
		listControls.setAlignmentX(Component.LEFT_ALIGNMENT);
		top.add(listControls);

		search.setIcon(IconTextField.Icon.SEARCH);
		search.setPreferredSize(new Dimension(PANEL_WIDTH, 30));
		search.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
		search.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		search.setHoverBackgroundColor(ColorScheme.DARK_GRAY_HOVER_COLOR);
		search.setToolTipText("Search conversations");
		search.setAlignmentX(Component.LEFT_ALIGNMENT);
		search.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				searchChanged();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				searchChanged();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				searchChanged();
			}
		});
		search.addClearListener(this::searchChanged);
		listControls.add(search);
		listControls.add(Box.createVerticalStrut(8));

		JButton newMessage = new JButton("New message");
		newMessage.setBackground(ACCENT);
		newMessage.setForeground(Color.WHITE);
		newMessage.setFocusPainted(false);
		newMessage.setAlignmentX(Component.LEFT_ALIGNMENT);
		newMessage.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
		newMessage.addActionListener(e -> showFriendPicker(true));
		listControls.add(newMessage);
		listControls.add(Box.createVerticalStrut(10));

		JPanel listHeader = new JPanel(new BorderLayout());
		listHeader.setOpaque(false);
		JLabel convLabel = new JLabel("Conversations");
		convLabel.setFont(FontManager.getRunescapeBoldFont());
		convLabel.setForeground(Color.WHITE);
		countLabel.setFont(FontManager.getRunescapeSmallFont());
		countLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		listHeader.add(convLabel, BorderLayout.WEST);
		listHeader.add(countLabel, BorderLayout.EAST);
		listHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
		listHeader.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
		listControls.add(listHeader);
		listControls.add(Box.createVerticalStrut(4));

		add(top, BorderLayout.NORTH);

		// ---- conversation list
		listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
		listPanel.setBackground(ColorScheme.DARK_GRAY_COLOR);
		JPanel listWrapper = new JPanel(new BorderLayout());
		listWrapper.setBackground(ColorScheme.DARK_GRAY_COLOR);
		listWrapper.add(listPanel, BorderLayout.NORTH);
		listScroll = new JScrollPane(listWrapper);
		listScroll.setBorder(null);
		listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		listScroll.getVerticalScrollBar().setUnitIncrement(16);
		// "Delete history" under the list, asking first
		JButton deleteHistory = new JButton("Delete history");
		deleteHistory.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		deleteHistory.setForeground(new Color(220, 120, 120));
		deleteHistory.setFocusPainted(false);
		deleteHistory.setToolTipText("Delete all saved PM history for this account");
		deleteHistory.addActionListener(e ->
		{
			int answer = javax.swing.JOptionPane.showConfirmDialog(this,
				"Delete all saved PM history for this account?\nThis can't be undone.",
				"Delete history", javax.swing.JOptionPane.YES_NO_OPTION, javax.swing.JOptionPane.WARNING_MESSAGE);
			if (answer == javax.swing.JOptionPane.YES_OPTION)
			{
				plugin.deleteAllHistory();
			}
		});
		JPanel listCard = new JPanel(new BorderLayout(0, 6));
		listCard.setOpaque(false);
		listCard.add(listScroll, BorderLayout.CENTER);
		listCard.add(deleteHistory, BorderLayout.SOUTH);
		center.add(listCard, "list");

		// ---- one conversation
		JPanel chat = new JPanel(new BorderLayout());
		chat.setOpaque(false);

		JPanel chatTop = new JPanel(new BorderLayout(6, 0));
		chatTop.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		chatTop.setBorder(new EmptyBorder(6, 6, 6, 6));
		JButton back = new JButton("<");
		back.setToolTipText("Back to conversations");
		back.setFocusPainted(false);
		back.setMargin(new Insets(2, 6, 2, 6));
		back.addActionListener(e -> plugin.selectConversation(null));
		chatTop.add(back, BorderLayout.WEST);
		// GridBag centres the name (and the status line, when shown) both ways in the box
		JPanel nameBox = new JPanel(new GridBagLayout());
		nameBox.setOpaque(false);
		chatName.setFont(FontManager.getRunescapeBoldFont());
		chatName.setForeground(Color.WHITE);
		chatWorld.setFont(FontManager.getRunescapeSmallFont());
		GridBagConstraints nc = new GridBagConstraints();
		nc.gridx = 0;
		nc.gridy = 0;
		nameBox.add(chatName, nc);
		nc.gridy = 1;
		nameBox.add(chatWorld, nc);
		chatTop.add(nameBox, BorderLayout.CENTER);
		// Same width as the back button on the right, so the name is centred in the whole box
		chatTop.add(Box.createHorizontalStrut(back.getPreferredSize().width), BorderLayout.EAST);
		chatSearch.setIcon(IconTextField.Icon.SEARCH);
		chatSearch.setPreferredSize(new Dimension(PANEL_WIDTH, 30));
		chatSearch.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		chatSearch.setHoverBackgroundColor(ColorScheme.DARK_GRAY_HOVER_COLOR);
		chatSearch.setToolTipText("Search this conversation");
		chatSearchTimer.setRepeats(false);
		chatSearch.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				chatSearchTimer.restart();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				chatSearchTimer.restart();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				chatSearchTimer.restart();
			}
		});
		chatSearch.addClearListener(chatSearchTimer::restart);
		JPanel chatHeader = new JPanel(new BorderLayout(0, 6));
		chatHeader.setOpaque(false);
		chatHeader.setBorder(new EmptyBorder(0, 0, 6, 0));
		chatHeader.add(chatTop, BorderLayout.NORTH);
		chatHeader.add(chatSearch, BorderLayout.SOUTH);
		chat.add(chatHeader, BorderLayout.NORTH);

		loadOlder.setFocusPainted(false);
		loadOlder.setAlignmentX(Component.CENTER_ALIGNMENT);
		loadOlder.addActionListener(e -> requestOlder());

		messagesPanel.setLayout(new BoxLayout(messagesPanel, BoxLayout.Y_AXIS));
		messagesPanel.setBackground(ColorScheme.DARK_GRAY_COLOR);
		JPanel messagesWrapper = new JPanel(new BorderLayout());
		messagesWrapper.setBackground(ColorScheme.DARK_GRAY_COLOR);
		messagesWrapper.add(messagesPanel, BorderLayout.NORTH);
		messagesScroll = new JScrollPane(messagesWrapper);
		messagesScroll.setBorder(null);
		messagesScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		messagesScroll.getVerticalScrollBar().setUnitIncrement(16);
		chat.add(messagesScroll, BorderLayout.CENTER);

		reply.setText(REPLY_TEXT);
		reply.setBackground(ACCENT);
		reply.setForeground(Color.WHITE);
		reply.setFocusPainted(false);
		reply.addActionListener(e ->
		{
			if (state != null && state.getSelected() != null)
			{
				plugin.openPmInterface(state.getSelected().getName());
			}
		});
		openTabButton.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		openTabButton.setForeground(Color.WHITE);
		openTabButton.setFocusPainted(false);
		openTabButton.setToolTipText("Open this conversation's tab and show it");
		openTabButton.addActionListener(e ->
		{
			if (state != null && state.getSelected() != null)
			{
				plugin.openTabFromPanel(state.getSelected().getKey());
			}
		});
		replyBox.setOpaque(false);
		replyBox.setBorder(new EmptyBorder(6, 0, 0, 0));
		layoutReplyBox(true);
		// "Delete this conversation" under the reply buttons, like "Delete history" under the list
		JButton deleteChat = new JButton("Delete this conversation");
		deleteChat.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		deleteChat.setForeground(new Color(220, 120, 120));
		deleteChat.setFocusPainted(false);
		deleteChat.setToolTipText("Delete this conversation and its saved history");
		deleteChat.addActionListener(e ->
		{
			PanelState current = state;
			PanelState.Summary selected = current != null ? current.getSelected() : null;
			if (selected == null)
			{
				return;
			}
			int answer = JOptionPane.showConfirmDialog(this,
				"Delete the whole conversation with " + selected.getName() + "?\nThis can't be undone.",
				"Delete conversation", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (answer == JOptionPane.YES_OPTION)
			{
				plugin.deleteConversation(selected.getKey());
			}
		});
		JPanel chatBottom = new JPanel(new BorderLayout(0, 6));
		chatBottom.setOpaque(false);
		chatBottom.add(replyBox, BorderLayout.NORTH);
		chatBottom.add(deleteChat, BorderLayout.SOUTH);
		chat.add(chatBottom, BorderLayout.SOUTH);

		center.add(chat, "chat");
		center.add(buildFriendPicker(), "pick");
		center.setOpaque(false);
		add(center, BorderLayout.CENTER);
	}

	/** Filters by name and preview right away, and searches the whole saved history in the background. */
	private void searchChanged()
	{
		String query = search.getText() == null ? "" : search.getText().trim();
		searchedFor = query;
		searchHits = java.util.Collections.emptySet();
		rebuildList(true);
		if (query.length() >= 3)
		{
			plugin.searchHistory(query, hits ->
			{
				// Ignore results for text that has since changed
				if (query.equals(searchedFor))
				{
					searchHits = hits;
					rebuildList(true);
				}
			});
		}
	}

	@Override
	public void onActivate()
	{
		plugin.setPanelVisible(true);
	}

	@Override
	public void onDeactivate()
	{
		plugin.setPanelVisible(false);
	}

	private void askNewMessage()
	{
		String name = JOptionPane.showInputDialog(this, "Player name:", "New message", JOptionPane.PLAIN_MESSAGE);
		if (name != null && !name.trim().isEmpty())
		{
			showFriendPicker(false);
			plugin.startConversation(name.trim());
		}
	}

	// ------------------------------------------------------------------ new message: pick an online friend

	private boolean pickingFriend;
	private final IconTextField friendSearch = new IconTextField();
	private final JPanel friendList = new JPanel();
	private List<PanelState.OnlineFriend> shownFriends = Collections.emptyList();

	private JPanel buildFriendPicker()
	{
		JPanel picker = new JPanel(new BorderLayout(0, 6));
		picker.setOpaque(false);

		JPanel top = new JPanel(new BorderLayout(6, 0));
		top.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		top.setBorder(new EmptyBorder(6, 6, 6, 6));
		JButton back = new JButton("<");
		back.setToolTipText("Back to conversations");
		back.setFocusPainted(false);
		back.setMargin(new Insets(2, 6, 2, 6));
		back.addActionListener(e -> showFriendPicker(false));
		top.add(back, BorderLayout.WEST);
		JLabel title = new JLabel("New message", SwingConstants.CENTER);
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);
		top.add(title, BorderLayout.CENTER);
		top.add(Box.createHorizontalStrut(back.getPreferredSize().width), BorderLayout.EAST);

		friendSearch.setIcon(IconTextField.Icon.SEARCH);
		friendSearch.setPreferredSize(new Dimension(PANEL_WIDTH, 30));
		friendSearch.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		friendSearch.setHoverBackgroundColor(ColorScheme.DARK_GRAY_HOVER_COLOR);
		friendSearch.setToolTipText("Search online friends");
		friendSearch.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				rebuildFriends(true);
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				rebuildFriends(true);
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				rebuildFriends(true);
			}
		});
		friendSearch.addClearListener(() -> rebuildFriends(true));

		JPanel north = new JPanel(new BorderLayout(0, 6));
		north.setOpaque(false);
		north.add(top, BorderLayout.NORTH);
		north.add(friendSearch, BorderLayout.SOUTH);
		picker.add(north, BorderLayout.NORTH);

		friendList.setLayout(new BoxLayout(friendList, BoxLayout.Y_AXIS));
		friendList.setBackground(ColorScheme.DARK_GRAY_COLOR);
		JPanel wrapper = new JPanel(new BorderLayout());
		wrapper.setBackground(ColorScheme.DARK_GRAY_COLOR);
		wrapper.add(friendList, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(wrapper);
		scroll.setBorder(null);
		scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		picker.add(scroll, BorderLayout.CENTER);

		JButton other = new JButton("Someone else...");
		other.setFocusPainted(false);
		other.setToolTipText("Type the name of a player who isn't in the list");
		other.addActionListener(e -> askNewMessage());
		picker.add(other, BorderLayout.SOUTH);
		return picker;
	}

	private void showFriendPicker(boolean show)
	{
		pickingFriend = show;
		if (show)
		{
			friendSearch.setText("");
			rebuildFriends(true);
			listControls.setVisible(false);
			cards.show(center, "pick");
		}
		else if (state == null || state.getSelected() == null)
		{
			listControls.setVisible(true);
			cards.show(center, "list");
		}
	}

	private void rebuildFriends(boolean force)
	{
		List<PanelState.OnlineFriend> all = state != null && state.getOnlineFriends() != null
			? state.getOnlineFriends() : Collections.emptyList();
		String filter = friendSearch.getText() == null ? "" : friendSearch.getText().trim().toLowerCase(Locale.ROOT);
		List<PanelState.OnlineFriend> items = new java.util.ArrayList<>();
		for (PanelState.OnlineFriend f : all)
		{
			if (filter.isEmpty() || f.getName().toLowerCase(Locale.ROOT).contains(filter))
			{
				items.add(f);
			}
		}
		if (!force && items.equals(shownFriends))
		{
			return;
		}
		shownFriends = items;

		friendList.removeAll();
		if (items.isEmpty())
		{
			JLabel empty = new JLabel(all.isEmpty() ? "No friends online" : "No matches");
			empty.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			empty.setBorder(new EmptyBorder(10, 4, 0, 0));
			friendList.add(empty);
		}
		for (PanelState.OnlineFriend f : items)
		{
			friendList.add(friendRow(f));
			friendList.add(Box.createVerticalStrut(4));
		}
		friendList.revalidate();
		friendList.repaint();
	}

	private JPanel friendRow(PanelState.OnlineFriend f)
	{
		JPanel row = new JPanel(new BorderLayout());
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setBorder(new EmptyBorder(7, 8, 7, 8));
		row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		JLabel name = new JLabel(f.getName() + " - World " + f.getWorld());
		name.setFont(FontManager.getRunescapeBoldFont());
		name.setForeground(ONLINE);
		row.add(name, BorderLayout.CENTER);
		row.setToolTipText("Send a message to " + f.getName());
		row.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e))
				{
					showFriendPicker(false);
					plugin.startConversation(f.getName());
				}
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			}
		});
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		return row;
	}

	// ------------------------------------------------------------------ updates

	void update(PanelState newState)
	{
		state = newState;
		ownNameLabel.setText(newState.getOwnName().isEmpty() ? "Not logged in" : newState.getOwnName());
		ownWorldLabel.setText(newState.getOwnWorld() > 0 ? "World " + newState.getOwnWorld() : " ");

		int n = newState.getConversations().size();
		countLabel.setText(n == 1 ? "1 chat" : n + " chats");

		// The empty-list text depends on being logged in, so rebuild when that changes
		boolean loginChanged = newState.isLoggedIn() != shownLoggedIn;
		shownLoggedIn = newState.isLoggedIn();
		rebuildList(loginChanged);

		PanelState.Summary selected = newState.getSelected();
		if (!newState.isLoggedIn())
		{
			// The history belongs to an account: nothing to show or search before logging in
			pickingFriend = false;
			shownChatKey = null;
			countLabel.setText(" ");
			listControls.setVisible(false);
			cards.show(center, "list");
		}
		else if (selected == null && pickingFriend)
		{
			shownChatKey = null;
			rebuildFriends(false);
			listControls.setVisible(false);
			cards.show(center, "pick");
		}
		else if (selected == null)
		{
			shownChatKey = null;
			listControls.setVisible(true);
			cards.show(center, "list");
		}
		else
		{
			pickingFriend = false;
			showChat(selected, newState.getSelectedMessages());
			listControls.setVisible(false);
			cards.show(center, "chat");
		}
	}

	private void rebuildList(boolean force)
	{
		if (state == null)
		{
			return;
		}

		String filter = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
		List<PanelState.Summary> items = new java.util.ArrayList<>();
		for (PanelState.Summary s : state.getConversations())
		{
			if (filter.isEmpty()
				|| s.getName().toLowerCase(Locale.ROOT).contains(filter)
				|| s.getPreview().toLowerCase(Locale.ROOT).contains(filter)
				|| searchHits.contains(s.getKey()))
			{
				items.add(s);
			}
		}

		if (!force && items.equals(shownList))
		{
			return;
		}
		shownList = items;

		listPanel.removeAll();
		if (items.isEmpty())
		{
			JLabel empty = new JLabel(!state.isLoggedIn() ? "Log in to see your chat history"
				: filter.isEmpty() ? "No conversations yet" : "No matches");
			empty.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			empty.setBorder(new EmptyBorder(10, 4, 0, 0));
			listPanel.add(empty);
		}
		for (PanelState.Summary s : items)
		{
			listPanel.add(card(s));
			listPanel.add(Box.createVerticalStrut(6));
		}
		listPanel.revalidate();
		listPanel.repaint();
	}

	private JPanel card(PanelState.Summary s)
	{
		JPanel card = new JPanel(new BorderLayout(0, 4));
		card.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		card.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 3, 0, 0, s.getUnread() > 0 ? ACCENT : ColorScheme.DARKER_GRAY_COLOR),
			new EmptyBorder(8, 8, 8, 8)));
		card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

		JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		JLabel name = new JLabel(nameWithWorld(s));
		name.setFont(FontManager.getRunescapeBoldFont());
		setChatIcon(name, s);
		name.setForeground(s.getWorld() > 0 ? ONLINE : Color.WHITE);
		row.add(name, BorderLayout.CENTER);

		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		right.setOpaque(false);
		JLabel time = new JLabel(formatTime(s.getLastTime()));
		time.setFont(FontManager.getRunescapeSmallFont());
		time.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		right.add(time);
		row.add(right, BorderLayout.EAST);
		card.add(row, BorderLayout.NORTH);

		JPanel bottom = new JPanel(new BorderLayout(6, 0));
		bottom.setOpaque(false);
		String previewText = (s.isLastOutgoing() ? "You: " : "") + s.getPreview();
		JLabel preview = new JLabel(previewText);
		preview.setFont(FontManager.getRunescapeSmallFont());
		preview.setForeground(s.getUnread() > 0 ? Color.WHITE : ColorScheme.LIGHT_GRAY_COLOR);
		bottom.add(preview, BorderLayout.CENTER);
		if (s.getUnread() > 0)
		{
			JLabel badge = new JLabel(String.valueOf(s.getUnread()), SwingConstants.CENTER);
			badge.setOpaque(true);
			badge.setBackground(ACCENT);
			badge.setForeground(Color.WHITE);
			badge.setFont(FontManager.getRunescapeSmallFont());
			badge.setBorder(new EmptyBorder(0, 5, 0, 5));
			bottom.add(badge, BorderLayout.EAST);
		}
		card.add(bottom, BorderLayout.CENTER);

		JPopupMenu menu = new JPopupMenu();
		JMenuItem open = new JMenuItem(s.isTabOpen() ? "Show tab in game" : "Open tab in game");
		open.addActionListener(e -> plugin.openTab(s.getKey()));
		menu.add(open);
		if (s.isTabOpen())
		{
			JMenuItem close = new JMenuItem("Close tab in game");
			close.addActionListener(e -> plugin.closeTab(s.getKey()));
			menu.add(close);
		}
		JMenuItem delete = new JMenuItem("Delete conversation");
		delete.addActionListener(e ->
		{
			int answer = JOptionPane.showConfirmDialog(this,
				"Delete the whole conversation with " + s.getName() + "?", "Delete conversation",
				JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (answer == JOptionPane.YES_OPTION)
			{
				plugin.deleteConversation(s.getKey());
			}
		});
		menu.add(delete);

		MouseAdapter listener = new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				if (SwingUtilities.isRightMouseButton(e))
				{
					menu.show(e.getComponent(), e.getX(), e.getY());
				}
				else if (SwingUtilities.isLeftMouseButton(e))
				{
					plugin.selectConversation(s.getKey());
				}
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				card.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				card.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			}
		};
		card.addMouseListener(listener);
		card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
		return card;
	}

	/** "Open tab" and "Reply (Tab)" side by side, or just "Reply (Tab)" when the tabs are turned off. */
	private void layoutReplyBox(boolean withOpenTab)
	{
		int wanted = withOpenTab ? 2 : 1;
		if (replyBox.getComponentCount() == wanted)
		{
			return;
		}
		replyBox.removeAll();
		replyBox.setLayout(new java.awt.GridLayout(1, wanted, 4, 0));
		if (withOpenTab)
		{
			replyBox.add(openTabButton);
		}
		replyBox.add(reply);
		replyBox.revalidate();
		replyBox.repaint();
	}

	private static void setChatIcon(JLabel label, PanelState.Summary s)
	{
		label.setIcon(s.getIcon() != null ? new javax.swing.ImageIcon(s.getIcon()) : null);
		label.setIconTextGap(3);
	}

	private void showChat(PanelState.Summary s, List<PmMessage> messages)
	{
		chatName.setText(nameWithWorld(s));
		setChatIcon(chatName, s);
		chatName.setForeground(s.getWorld() > 0 ? ONLINE : Color.WHITE);
		// Online friends show their world in the name, so no second line is needed
		chatWorld.setVisible(s.getWorld() <= 0);
		if (s.getWorld() <= 0)
		{
			chatWorld.setText(s.getWorld() == 0 ? "Offline" : "Not on friends list");
			chatWorld.setForeground(OFFLINE);
		}

		// Friends who are offline can't be messaged
		boolean offline = s.getWorld() == 0;
		reply.setEnabled(!offline);
		reply.setText(offline ? "Offline" : REPLY_TEXT);
		// Without the tabs there is nothing to open
		layoutReplyBox(plugin.tabsShown());

		if (!s.getKey().equals(shownChatKey))
		{
			olderMessages = new java.util.ArrayList<>();
			olderExhausted = false;
			// A new conversation starts unfiltered
			if (!chatQuery.isEmpty() || !chatSearch.getText().isEmpty())
			{
				chatQuery = "";
				chatSearchTimer.stop();
				chatSearch.setText("");
				chatSearchTimer.stop();
			}
		}
		else if (!chatQuery.isEmpty())
		{
			// Keep showing the search results
			return;
		}
		long last = messages.isEmpty() ? 0 : messages.get(messages.size() - 1).getTimestamp();
		if (s.getKey().equals(shownChatKey) && messages.size() == shownChatSize && last == shownChatLast)
		{
			return;
		}
		shownChatKey = s.getKey();
		shownChatSize = messages.size();
		shownChatLast = last;
		renderChat(s, messages, true);
	}

	private void renderChat(PanelState.Summary s, List<PmMessage> recent, boolean scrollToBottom)
	{
		List<PmMessage> messages = new java.util.ArrayList<>(olderMessages);
		messages.addAll(recent);

		messagesPanel.removeAll();
		boolean moreOnDisk = !olderExhausted && s.getStoredTotal() > messages.size();
		if (moreOnDisk)
		{
			loadOlder.setText(loadingOlder ? "Loading..." : "Load older messages");
			loadOlder.setEnabled(!loadingOlder);
			JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 4));
			row.setOpaque(false);
			row.add(loadOlder);
			row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
			messagesPanel.add(row);
		}
		if (messages.isEmpty())
		{
			JLabel empty = new JLabel("No messages yet");
			empty.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			empty.setBorder(new EmptyBorder(10, 4, 0, 0));
			messagesPanel.add(empty);
		}
		addMessages(messages);
		messagesPanel.revalidate();
		messagesPanel.repaint();
		if (scrollToBottom)
		{
			SwingUtilities.invokeLater(() ->
				messagesScroll.getVerticalScrollBar().setValue(messagesScroll.getVerticalScrollBar().getMaximum()));
		}
	}

	/** The messages as bubbles, with a date line before each new day. */
	private void addMessages(List<PmMessage> messages)
	{
		String lastDay = null;
		SimpleDateFormat dayFormat = new SimpleDateFormat("EEEE d. MMMM", Locale.ENGLISH);
		for (PmMessage m : messages)
		{
			String day = dayFormat.format(new Date(m.getTimestamp()));
			if (!day.equals(lastDay))
			{
				lastDay = day;
				JLabel dayLabel = new JLabel(day, SwingConstants.CENTER);
				dayLabel.setFont(FontManager.getRunescapeSmallFont());
				dayLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
				dayLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
				JPanel dayRow = new JPanel(new BorderLayout());
				dayRow.setOpaque(false);
				dayRow.setBorder(new EmptyBorder(6, 0, 4, 0));
				dayRow.add(dayLabel, BorderLayout.CENTER);
				dayRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, dayRow.getPreferredSize().height));
				messagesPanel.add(dayRow);
			}
			messagesPanel.add(bubble(m));
			messagesPanel.add(Box.createVerticalStrut(4));
		}
	}

	/** Filters the open conversation by the search text, or shows it normally again when it's cleared. */
	private void runChatSearch()
	{
		PanelState current = state;
		PanelState.Summary s = current != null ? current.getSelected() : null;
		if (s == null)
		{
			return;
		}
		String q = chatSearch.getText() == null ? "" : chatSearch.getText().trim();
		chatQuery = q;
		if (q.isEmpty())
		{
			// Back to the normal view
			shownChatSize = -1;
			showChat(s, current.getSelectedMessages());
			return;
		}
		String key = s.getKey();
		plugin.searchConversation(key, q, results ->
		{
			if (key.equals(shownChatKey) && q.equals(chatQuery))
			{
				renderSearchResults(results, q);
			}
		});
	}

	private void renderSearchResults(List<PmMessage> results, String query)
	{
		messagesPanel.removeAll();
		JLabel header = new JLabel(results.isEmpty() ? "No messages contain \"" + query + "\""
			: results.size() == 1 ? "1 message contains \"" + query + "\""
			: results.size() + " messages contain \"" + query + "\"");
		header.setFont(FontManager.getRunescapeSmallFont());
		header.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		header.setBorder(new EmptyBorder(4, 4, 4, 0));
		header.setAlignmentX(Component.LEFT_ALIGNMENT);
		JPanel headerRow = new JPanel(new BorderLayout());
		headerRow.setOpaque(false);
		headerRow.add(header, BorderLayout.WEST);
		headerRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, headerRow.getPreferredSize().height));
		messagesPanel.add(headerRow);
		addMessages(results);
		messagesPanel.revalidate();
		messagesPanel.repaint();
		SwingUtilities.invokeLater(() ->
			messagesScroll.getVerticalScrollBar().setValue(messagesScroll.getVerticalScrollBar().getMaximum()));
	}

	private static final int OLDER_PAGE = 200;

	private void requestOlder()
	{
		if (state == null || state.getSelected() == null || loadingOlder)
		{
			return;
		}
		PanelState.Summary s = state.getSelected();
		List<PmMessage> recent = state.getSelectedMessages();
		String key = s.getKey();
		loadingOlder = true;
		renderChat(s, recent, false);

		plugin.loadOlder(key, olderMessages.size() + recent.size(), OLDER_PAGE, older ->
		{
			loadingOlder = false;
			if (!key.equals(shownChatKey))
			{
				return;
			}
			if (older.size() < OLDER_PAGE)
			{
				olderExhausted = true;
			}
			// Keep the view where it was: remember the distance from the bottom
			javax.swing.JScrollBar bar = messagesScroll.getVerticalScrollBar();
			int fromBottom = bar.getMaximum() - bar.getValue();
			List<PmMessage> combined = new java.util.ArrayList<>(older);
			combined.addAll(olderMessages);
			olderMessages = combined;
			PanelState current = state;
			if (current != null && current.getSelected() != null && key.equals(current.getSelected().getKey()))
			{
				renderChat(current.getSelected(), current.getSelectedMessages(), false);
			}
			SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum() - fromBottom));
		});
	}

	private JPanel bubble(PmMessage m)
	{
		javax.swing.JComponent text;
		String withEmojis = m.getRich() == null ? plugin.withEmojis(m.getText()) : null;
		if (withEmojis != null)
		{
			text = new RichTextLabel(withEmojis, FontManager.getRunescapeFont(), Color.WHITE, null, BUBBLE_WIDTH,
				plugin::keptIcon);
		}
		else if (m.getRich() != null && m.getRich().contains("<icon="))
		{
			// A chat command answer with icons (e.g. RuneProfile): show them, with its colours
			text = new RichTextLabel(m.getRich(), FontManager.getRunescapeFont(), Color.WHITE,
				plugin.commandHighlightColor(), BUBBLE_WIDTH, plugin::keptIcon);
		}
		else
		{
			JLabel label = new JLabel("<html><div style='width:" + BUBBLE_WIDTH + "px'>" + escape(m.getText()) + "</div></html>");
			label.setForeground(Color.WHITE);
			label.setFont(FontManager.getRunescapeFont());
			text = label;
		}

		JLabel time = new JLabel(new SimpleDateFormat("HH:mm").format(new Date(m.getTimestamp())));
		time.setFont(FontManager.getRunescapeSmallFont());
		time.setForeground(new Color(200, 200, 200));

		JPanel bubble = new JPanel(new BorderLayout(0, 2));
		bubble.setBackground(m.isOutgoing() ? MY_BUBBLE : THEIR_BUBBLE);
		bubble.setBorder(new EmptyBorder(5, 7, 4, 7));
		bubble.add(text, BorderLayout.CENTER);
		time.setHorizontalAlignment(m.isOutgoing() ? SwingConstants.RIGHT : SwingConstants.LEFT);
		bubble.add(time, BorderLayout.SOUTH);

		JPanel row = new JPanel(new FlowLayout(m.isOutgoing() ? FlowLayout.RIGHT : FlowLayout.LEFT, 0, 0));
		row.setOpaque(false);
		row.add(bubble);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		return row;
	}

	private static String nameWithWorld(PanelState.Summary s)
	{
		return s.getWorld() > 0 ? s.getName() + " - World " + s.getWorld() : s.getName();
	}

	private static String formatTime(long time)
	{
		if (time <= 0)
		{
			return "";
		}
		Calendar now = Calendar.getInstance();
		Calendar then = Calendar.getInstance();
		then.setTimeInMillis(time);
		boolean today = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
			&& now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
		return new SimpleDateFormat(today ? "HH:mm" : "dd.MM").format(new Date(time));
	}

	private static String escape(String s)
	{
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

}
