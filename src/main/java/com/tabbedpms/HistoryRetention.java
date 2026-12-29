package com.tabbedpms;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** How long saved PM history is kept. */
@Getter
@RequiredArgsConstructor
public enum HistoryRetention
{
	FOREVER("Forever", -1),
	WEEK("7 days", 7L * 24 * 60 * 60 * 1000),
	DAY("24 hours", 24L * 60 * 60 * 1000),
	NOTHING("Nothing", 0);

	private final String label;
	/** How long messages are kept in milliseconds; -1 for always, 0 for not at all. */
	private final long millis;

	/** Messages older than this are dropped; 0 when everything is kept. */
	long cutoff(long now)
	{
		return millis < 0 ? 0 : now - millis;
	}

	@Override
	public String toString()
	{
		return label;
	}
}
