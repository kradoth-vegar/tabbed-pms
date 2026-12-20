package com.tabbedpms;

import lombok.RequiredArgsConstructor;

/** How the tabs are protected against accidental clicks. */
@RequiredArgsConstructor
public enum TabLock
{
	OFF("Off"),
	BUTTON("Lock button"),
	HOTKEY("Hold hotkey");

	private final String name;

	@Override
	public String toString()
	{
		return name;
	}
}
