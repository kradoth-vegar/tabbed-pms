package com.tabbedpms;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum HistoryLimit
{
	_500("500", 500),
	_1000("1 000", 1000),
	_5000("5 000", 5000),
	_20000("20 000", 20000),
	UNLIMITED("Unlimited", 0);

	private final String label;
	/** 0 = no limit */
	private final int limit;

	@Override
	public String toString()
	{
		return label;
	}
}
