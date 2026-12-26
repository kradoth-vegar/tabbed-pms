package com.tabbedpms;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import javax.swing.JComponent;

/**
 * A wrapped message for the side panel with the colours and icons of a chat command answer
 * (e.g. RuneProfile's item icons), which a plain label can't show.
 */
class RichTextLabel extends JComponent
{
	private static final Pattern TAG = Pattern.compile("<([^>]*)>");

	/** A word (with its trailing space) or an icon. */
	private static class Piece
	{
		String text;
		Color color;
		BufferedImage icon;
	}

	private final List<Piece> pieces = new ArrayList<>();
	private final int wrapWidth;
	private Dimension size;

	RichTextLabel(String rich, Font font, Color textColor, @Nullable Color highlight, int wrapWidth,
		Function<String, BufferedImage> icons)
	{
		this.wrapWidth = wrapWidth;
		setFont(font);
		setOpaque(false);

		Color color = textColor;
		Matcher m = TAG.matcher(rich);
		int last = 0;
		while (m.find())
		{
			addWords(rich.substring(last, m.start()), color);
			last = m.end();
			String tag = m.group(1);
			if (tag.equals("lt"))
			{
				addWords("<", color);
			}
			else if (tag.equals("gt"))
			{
				addWords(">", color);
			}
			else if (tag.startsWith("col=") && tag.length() >= 10)
			{
				try
				{
					color = highlight != null ? highlight : new Color(Integer.parseInt(tag.substring(4, 10), 16));
				}
				catch (NumberFormatException ignored)
				{
					// keep the colour
				}
			}
			else if (tag.equals("/col") || tag.equals("colNORMAL"))
			{
				color = textColor;
			}
			else if (tag.equals("colHIGHLIGHT"))
			{
				color = highlight != null ? highlight : Color.WHITE;
			}
			else if (tag.startsWith("icon="))
			{
				BufferedImage img = icons.apply(tag.substring(5));
				if (img != null)
				{
					Piece p = new Piece();
					p.icon = img;
					pieces.add(p);
				}
			}
		}
		addWords(rich.substring(last), color);
	}

	private void addWords(String s, Color color)
	{
		int start = 0;
		for (int i = 0; i < s.length(); i++)
		{
			if (s.charAt(i) == ' ')
			{
				addWord(s.substring(start, i + 1), color);
				start = i + 1;
			}
		}
		if (start < s.length())
		{
			addWord(s.substring(start), color);
		}
	}

	private void addWord(String word, Color color)
	{
		Piece p = new Piece();
		p.text = word;
		p.color = color;
		pieces.add(p);
	}

	/** Lays the pieces out; with a graphics context it also draws them. @return the size used */
	private Dimension layout(@Nullable Graphics2D g)
	{
		FontMetrics fm = getFontMetrics(getFont());
		int lineHeight = fm.getHeight();
		int x = 0;
		int y = 0;
		int widest = 0;
		for (Piece p : pieces)
		{
			int w = p.icon != null ? p.icon.getWidth() + 1 : fm.stringWidth(p.text);
			if (x > 0 && x + w > wrapWidth)
			{
				x = 0;
				y += lineHeight;
			}
			if (g != null)
			{
				if (p.icon != null)
				{
					g.drawImage(p.icon, x, y + (lineHeight - p.icon.getHeight()) / 2, null);
				}
				else
				{
					g.setColor(p.color);
					g.drawString(p.text, x, y + fm.getAscent());
				}
			}
			x += w;
			widest = Math.max(widest, x);
		}
		return new Dimension(Math.min(widest, wrapWidth), y + lineHeight);
	}

	@Override
	public Dimension getPreferredSize()
	{
		if (size == null)
		{
			size = layout(null);
		}
		return size;
	}

	@Override
	protected void paintComponent(Graphics g)
	{
		Graphics2D g2 = (Graphics2D) g.create();
		try
		{
			g2.setFont(getFont());
			layout(g2);
		}
		finally
		{
			g2.dispose();
		}
	}
}
