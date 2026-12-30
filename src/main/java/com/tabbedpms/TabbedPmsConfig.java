package com.tabbedpms;

import java.awt.Color;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Keybind;

@ConfigGroup(TabbedPmsConfig.GROUP)
public interface TabbedPmsConfig extends Config
{
	String GROUP = "tabbedpms";

	@ConfigSection(
		name = "History",
		description = "How your PM history is kept and shown",
		position = 19
	)
	String historySection = "history";

	@ConfigSection(
		name = "Split window",
		description = "When the game's \"Split friends private chat\" setting is on, the PM tabs and conversations get "
			+ "their own window instead of sitting above the chatbox. Hold Alt and drag to move it, and drag the grip "
			+ "in its corner to resize it. Alt + right-click puts it back in its default place",
		position = 20
	)
	String windowSection = "window";

	@ConfigSection(
		name = "Tab lock",
		description = "Stop the tabs from catching clicks meant for the game, e.g. in combat",
		position = 21
	)
	String lockSection = "lock";

	@ConfigItem(
		keyName = "tabLock",
		name = "Tab lock",
		description = "Lock button: a lock stone right of the tabs turns clicking on the tabs on and off. "
			+ "Hold hotkey: the tabs only take clicks while the hotkey is held. "
			+ "While locked, clicks on the tabs go to the game",
		position = 1,
		section = lockSection
	)
	default TabLock tabLock()
	{
		return TabLock.BUTTON;
	}

	@ConfigItem(
		keyName = "unlockHotkey",
		name = "Unlock hotkey",
		description = "With 'Hold hotkey', hold this to click the tabs",
		position = 2,
		section = lockSection
	)
	default Keybind unlockHotkey()
	{
		return Keybind.CTRL;
	}

	@ConfigItem(keyName = "windowX", name = "", description = "", hidden = true)
	default int windowX()
	{
		return -1;
	}

	@ConfigItem(keyName = "windowY", name = "", description = "", hidden = true)
	default int windowY()
	{
		return -1;
	}

	/**
	 * Which corner of the game window the split window keeps its distance to (windowX/windowY are then the
	 * distances from that corner's edges): bit 1 = right edge, bit 2 = bottom edge. -1: windowX/windowY are
	 * the top-left corner, as saved by older versions.
	 */
	@ConfigItem(keyName = "windowAnchor", name = "", description = "", hidden = true)
	default int windowAnchor()
	{
		return -1;
	}

	@ConfigItem(keyName = "windowWidth", name = "", description = "", hidden = true)
	default int windowWidth()
	{
		return -1;
	}

	@ConfigItem(keyName = "windowHeight", name = "", description = "", hidden = true)
	default int windowHeight()
	{
		return -1;
	}

	@ConfigItem(
		keyName = "tabsLockEngaged",
		name = "",
		description = "",
		hidden = true
	)
	default boolean tabsLocked()
	{
		return false;
	}

	@ConfigSection(
		name = "Hover info",
		description = "Hold a key while hovering a tab to see more about the player",
		position = 22
	)
	String hoverSection = "hover";

	@ConfigItem(
		keyName = "notesHotkey",
		name = "Show notes",
		description = "Hold this while hovering a tab to see the player's note from the Friend Notes plugin",
		position = 1,
		section = hoverSection
	)
	default Keybind notesHotkey()
	{
		return Keybind.SHIFT;
	}

	@ConfigItem(
		keyName = "namesHotkey",
		name = "Show previous names",
		description = "Hold this while hovering a tab to see the player's previous names",
		position = 2,
		section = hoverSection
	)
	default Keybind namesHotkey()
	{
		return Keybind.CTRL;
	}

	@Alpha
	@ConfigItem(
		keyName = "tooltipBg",
		name = "Tooltip background",
		description = "Background of the box with the note, previous names or \"Offline\"",
		position = 3,
		section = hoverSection
	)
	default Color tooltipBackground()
	{
		return new Color(70, 61, 50, 200);
	}

	@ConfigItem(
		keyName = "tooltipNameColour",
		name = "Tooltip name",
		description = "Color of the player's name at the top of the box",
		position = 4,
		section = hoverSection
	)
	default Color tooltipNameColor()
	{
		return new Color(0x00FFFF);
	}

	@ConfigItem(
		keyName = "tooltipTextColor",
		name = "Tooltip text",
		description = "Color of the notes and previous names in the box",
		position = 5,
		section = hoverSection
	)
	default Color tooltipTextColor()
	{
		return Color.WHITE;
	}

	@ConfigSection(
		name = "Colors",
		description = "Colors of tabs and messages",
		position = 23
	)
	String colorSection = "colors";

	@ConfigItem(
		keyName = "showTabs",
		name = "Show PM tabs",
		description = "Show the PM tabs above the chatbox, or in the split window when the game's \"Split friends private chat\" "
			+ "setting is on. Turn off to only use the saved history in the side panel",
		position = 0
	)
	default boolean showTabs()
	{
		return true;
	}



	@ConfigItem(
		keyName = "openWindowOnSend",
		name = "Open window on send",
		description = "When you send a PM, open the minimized split window to show the conversation",
		position = 1,
		section = windowSection
	)
	default boolean openWindowOnSend()
	{
		return true;
	}

	@ConfigItem(
		keyName = "windowAllTab",
		name = "All tab",
		description = "Show an \"All\" tab in the split window with every private message. Without it, the window "
			+ "shows just its tabs until you open a player's tab",
		position = 2,
		section = windowSection
	)
	default boolean windowAllTab()
	{
		return true;
	}

	@ConfigItem(
		keyName = "windowTabs",
		name = "Tabs",
		description = "Where the tabs go in the open split window: above the messages, or below them",
		position = 3,
		section = windowSection
	)
	default MinimizedTabs windowTabs()
	{
		return MinimizedTabs.BOTTOM;
	}

	@ConfigItem(
		keyName = "minimizedTabs",
		name = "Minimized tabs",
		description = "Where the tabs of the split window go when you minimize it by clicking the open tab: "
			+ "at the top of the window's place, or at the bottom",
		position = 4,
		section = windowSection
	)
	default MinimizedTabs minimizedTabs()
	{
		return MinimizedTabs.BOTTOM;
	}

	@ConfigItem(
		keyName = "fadeMessages",
		name = "Fade messages",
		description = "Fade out the split window's messages, from the top down, after a while without PMs. They come "
			+ "back for a PM in the conversation you're looking at (or on the All tab), when you send one, type a "
			+ "reply or open a tab. The tabs stay",
		position = 5,
		section = windowSection
	)
	default boolean fadeMessages()
	{
		return false;
	}

	@net.runelite.client.config.Range(min = 1, max = 600)
	@net.runelite.client.config.Units(net.runelite.client.config.Units.SECONDS)
	@ConfigItem(
		keyName = "fadeDelay",
		name = "Display duration",
		description = "Seconds without PM activity before the messages start to fade",
		position = 6,
		section = windowSection
	)
	default int fadeDelay()
	{
		return 10;
	}

	@net.runelite.client.config.Range(min = 0, max = 30)
	@net.runelite.client.config.Units(net.runelite.client.config.Units.SECONDS)
	@ConfigItem(
		keyName = "fadeDuration",
		name = "Fade duration",
		description = "How many seconds the fade takes. 0 hides the messages at once",
		position = 7,
		section = windowSection
	)
	default int fadeDuration()
	{
		return 1;
	}

	@ConfigItem(
		keyName = "fadeReveal",
		name = "On new PM",
		description = "What comes back when a PM arrives or is sent after the messages have faded: only the new "
			+ "messages, like the game's split chat, or the whole conversation. Scroll up or open a tab to see the rest",
		position = 8,
		section = windowSection
	)
	default FadeReveal fadeReveal()
	{
		return FadeReveal.NEW_MESSAGES;
	}

	@ConfigItem(
		keyName = "windowScrollbar",
		name = "Scrollbar",
		description = "Show a scrollbar in the split window. You can scroll with the mouse wheel either way",
		position = 9,
		section = windowSection
	)
	default boolean windowScrollbar()
	{
		return false;
	}

	@net.runelite.client.config.Range(min = 0, max = 30)
	@ConfigItem(
		keyName = "windowMaxLines",
		name = "Max lines",
		description = "The split window grows with the lines it shows, up to this many, and keeps the bottom edge "
			+ "where it is (top edge when it's near the top of the screen). The grip then only changes the width. "
			+ "0 keeps the height you drag it to",
		position = 10,
		section = windowSection
	)
	default int windowMaxLines()
	{
		return 8;
	}

	@net.runelite.client.config.Range(min = 1, max = 20)
	@ConfigItem(
		keyName = "maxVisibleTabs",
		name = "Max tabs shown",
		description = "How many PM tabs to show at once. With more, arrows appear to scroll through them",
		position = 3
	)
	default int maxVisibleTabs()
	{
		return 5;
	}

	@ConfigItem(
		keyName = "hideSidebarIcon",
		name = "Hide sidebar icon",
		description = "Hide the Tabbed Private Messages icon in RuneLite's sidebar, and with it the side panel with all your "
			+ "conversations. History is still saved",
		position = 13
	)
	default boolean hideSidebarIcon()
	{
		return false;
	}


	@ConfigItem(
		keyName = "tabReply",
		name = "Tab replies to open tab",
		description = "When a PM tab is open, pressing Tab starts a private message to that player instead of the last person who messaged you",
		position = 2
	)
	default boolean tabReply()
	{
		return true;
	}

	@ConfigItem(
		keyName = "openOnIncoming",
		name = "Open tab on new PM",
		description = "Open (or reopen) a tab when someone sends you a private message",
		position = 1
	)
	default boolean openOnIncoming()
	{
		return true;
	}


	@ConfigItem(
		keyName = "showInNormalChat",
		name = "Show PMs in normal chat",
		description = "Also show private messages in the normal chat (All/Private) when 'Split friends private chat' "
			+ "is off in the game settings. With it on, the split window shows them instead",
		position = 9
	)
	default boolean showInNormalChat()
	{
		return true;
	}

	@ConfigItem(
		keyName = "flashUnread",
		name = "Flash unread tabs",
		description = "Make a tab flash until you have read the new messages in it",
		position = 4
	)
	default boolean flashUnread()
	{
		return true;
	}

	@ConfigItem(
		keyName = "privateTabMarksRead",
		name = "Private tab marks read",
		description = "Stop tabs flashing while the game's own Private chat tab is open, since the messages show there",
		position = 5
	)
	default boolean privateTabMarksRead()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showTimestamps",
		name = "Show timestamps",
		description = "Show the time of each message",
		position = 7
	)
	default boolean showTimestamps()
	{
		return true;
	}

	@ConfigItem(
		keyName = "dateSeparators",
		name = "Date lines",
		description = "Show a line with the date between messages from different days",
		position = 4,
		section = historySection
	)
	default boolean dateSeparators()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyOnPm",
		name = "Notify on PM",
		description = "A RuneLite notification when a PM arrives and its conversation isn't on screen",
		position = 10
	)
	default net.runelite.client.config.Notification notifyOnPm()
	{
		return net.runelite.client.config.Notification.OFF;
	}

	@net.runelite.client.config.Range(min = 0, max = 1440)
	@net.runelite.client.config.Units(net.runelite.client.config.Units.MINUTES)
	@ConfigItem(
		keyName = "closeInactiveTabs",
		name = "Close idle tabs after",
		description = "Close a tab after this many minutes without messages. Pinned tabs, the open tab and tabs "
			+ "with unread messages stay. 0 keeps tabs open. The history stays in the side panel",
		position = 6
	)
	default int closeInactiveTabs()
	{
		return 0;
	}

	@ConfigItem(
		keyName = "keepHistory",
		name = "Keep history",
		description = "How long your PMs are saved on this computer (per account). Older messages are deleted. "
			+ "\"Nothing\" saves nothing and deletes the saved history; the other History settings then only "
			+ "apply to this session's messages",
		position = 1,
		section = historySection
	)
	default HistoryRetention keepHistory()
	{
		return HistoryRetention.FOREVER;
	}

	@ConfigItem(
		keyName = "tabHistory",
		name = "Display history in tabs",
		description = "How far back the tabs and the split window show messages. \"Nothing\" shows only this "
			+ "session's messages. Never shows more than Keep history saves. The side panel always has all saved history",
		position = 2,
		section = historySection
	)
	default HistoryRetention tabHistory()
	{
		return HistoryRetention.FOREVER;
	}

	@ConfigItem(
		keyName = "historyLimit",
		name = "Messages per player",
		description = "How many messages to keep per conversation in the saved history, on top of Keep history. "
			+ "The newest 500 are always kept in memory; older ones can be loaded in the side panel",
		position = 3,
		section = historySection
	)
	default HistoryLimit historyLimit()
	{
		return HistoryLimit.UNLIMITED;
	}

	@net.runelite.client.config.Range(min = 0, max = 100)
	@net.runelite.client.config.Units(net.runelite.client.config.Units.PERCENT)
	@ConfigItem(
		keyName = "tabOpacity",
		name = "Tab opacity",
		description = "How solid the tab stones are, from 0% (see-through, only the names show) to 100% (solid)",
		position = 0,
		section = colorSection
	)
	default int tabOpacity()
	{
		return 100;
	}

	@ConfigItem(
		keyName = "tabTextColor",
		name = "Tab text",
		description = "Color of the names on the tabs",
		position = 1,
		section = colorSection
	)
	default Color tabTextColor()
	{
		return new Color(0x00FFFF);
	}

	@ConfigItem(
		keyName = "pmTextColor",
		name = "Message text",
		description = "Color of the message text. Leave empty to use the game's private message color",
		position = 2,
		section = colorSection
	)
	Color pmTextColor();

	@ConfigItem(
		keyName = "theirNameColor",
		name = "Their name",
		description = "Color of the other player's name. Leave empty to use the game's color",
		position = 3,
		section = colorSection
	)
	Color theirNameColor();

	@net.runelite.client.config.Alpha
	@ConfigItem(
		keyName = "earlierSessionsColor",
		name = "Earlier sessions",
		description = "Color of saved messages from before you logged in this time, so they stand apart from new ones. "
			+ "Set the alpha to 0 to show them in the normal colors",
		position = 5,
		section = historySection
	)
	default Color earlierSessionColor()
	{
		return new Color(100, 100, 100);
	}

	@ConfigItem(
		keyName = "commandHighlightColor",
		name = "Command highlights",
		description = "Color of the highlighted parts of chat command answers, e.g. the boss and kill count from "
			+ "!kc. Leave empty to use the game's colors",
		position = 8,
		section = colorSection
	)
	Color commandHighlightColor();

	@ConfigItem(
		keyName = "yourNameColor",
		name = "Your name",
		description = "Color of your own name. Leave empty to use the game's color",
		position = 4,
		section = colorSection
	)
	Color yourNameColor();

	@Alpha
	@ConfigItem(
		keyName = "tabFlashColor",
		name = "Flash",
		description = "Color an unread tab pulses with. Lower the alpha for a softer pulse",
		position = 5,
		section = colorSection
	)
	default Color flashColor()
	{
		return new Color(0, 255, 255, 190);
	}

	@Alpha
	@ConfigItem(
		keyName = "chatboxBackground",
		name = "Chatbox background",
		description = "Extra background behind a conversation in the chatbox. Fully transparent keeps the game's own chatbox background; set it if you use a transparent chatbox",
		position = 6,
		section = colorSection
	)
	default Color chatboxBackground()
	{
		return new Color(0, 0, 0, 0);
	}

	@Alpha
	@ConfigItem(
		keyName = "windowBackground",
		name = "Window background",
		description = "Background of the split window",
		position = 10,
		section = windowSection
	)
	default Color windowBackground()
	{
		return new Color(30, 27, 22, 0);
	}

	@Alpha
	@ConfigItem(
		keyName = "windowBorderColor",
		name = "Window border",
		description = "Border around the split window. Set the alpha to 0 to hide it",
		position = 11,
		section = windowSection
	)
	default Color windowBorder()
	{
		return new Color(15, 12, 9, 0);
	}
}
