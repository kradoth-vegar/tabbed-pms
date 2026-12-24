package com.tabbedpms;

import lombok.RequiredArgsConstructor;

/** What the faded split window shows when a PM brings it back. */
@RequiredArgsConstructor
public enum FadeReveal
{
	NEW_MESSAGES("New messages only"),
	CONVERSATION("Whole conversation");

	private final String name;

	@Override
	public String toString()
	{
		return name;
	}
}
