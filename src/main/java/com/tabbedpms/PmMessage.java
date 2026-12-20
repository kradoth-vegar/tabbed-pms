package com.tabbedpms;

import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Value;

@Value
@AllArgsConstructor
class PmMessage
{
	long timestamp;
	boolean outgoing;
	/** The other player in the conversation. */
	String partner;
	/** Plain text, without any formatting. */
	String text;
	/**
	 * The same text with the game's colour tags, e.g. a chat command answer with highlighted
	 * numbers, or null when it is all one colour.
	 */
	@Nullable
	String rich;

	PmMessage(long timestamp, boolean outgoing, String partner, String text)
	{
		this(timestamp, outgoing, partner, text, null);
	}
}
