package com.tabbedpms;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

public class TabbedPmsPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(TabbedPmsPlugin.class);
		RuneLite.main(args);
	}
}
