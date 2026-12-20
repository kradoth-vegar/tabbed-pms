package com.betterpms;

import lombok.Value;

@Value
class PmMessage
{
	long timestamp;
	boolean outgoing;
	/** The other player in the conversation. */
	String partner;
	String text;
}
