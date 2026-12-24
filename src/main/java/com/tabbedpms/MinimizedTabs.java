package com.tabbedpms;

import lombok.RequiredArgsConstructor;

/** Top or bottom: where the split window's tabs sit. */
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
