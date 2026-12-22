package com.tabbedpms;

import lombok.RequiredArgsConstructor;

/** Where the tabs of the separate PM window sit when it is minimized. */
@RequiredArgsConstructor
public enum MinimizedTabs
{
	TOP("Top"),
	BOTTOM("Bottom");

	private final String name;

	@Override
	public String toString()
	{
		return name;
	}
}
