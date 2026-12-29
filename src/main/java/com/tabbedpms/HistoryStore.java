package com.tabbedpms;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

/**
 * PM history on disk: one folder per account, one append-only file per conversation (a JSON object
 * per line), and a small index with names. Saving a message only appends one line, so it costs the
 * same however long the history gets. All methods do file I/O: call them from the executor thread.
 */
@Slf4j
class HistoryStore
{
	static class SavedMessage
	{
		long t;
		boolean o;
		String x;
		/** The text with colour tags, if it has more than one colour. */
		String r;

		SavedMessage()
		{
		}

		SavedMessage(long t, boolean o, String x)
		{
			this.t = t;
			this.o = o;
			this.x = x;
		}

		SavedMessage(long t, boolean o, String x, String r)
		{
			this(t, o, x);
			this.r = r;
		}
	}

	static class IndexEntry
	{
		String name;
		List<String> previousNames = new ArrayList<>();
		/** Chat icon index, or null for none/unknown. */
		Integer icon;
	}

	static class Index
	{
		int version = 2;
		Map<String, IndexEntry> conversations = new LinkedHashMap<>();
	}

	/** One conversation as loaded at login: only the newest messages, plus how many there are in total. */
	static class Loaded
	{
		String key;
		String name;
		List<String> previousNames;
		Integer icon;
		List<SavedMessage> recent;
		int total;
	}

	// ---- the old single-file format, only read to migrate it
	private static class LegacyConversation
	{
		String name;
		List<String> previousNames;
		List<SavedMessage> messages;
	}

	private static class LegacyHistory
	{
		List<LegacyConversation> conversations;
	}

	private final Gson gson;
	private final Filepath root;

	HistoryStore(Gson gson, Filepath root)
	{
		this.gson = gson;
		this.root = root;
	}

	private Filepath dir(long account)
	{
		return root.joinSegment(Long.toString(account));
	}

	private Filepath file(long account, String key)
	{
		return dir(account).joinSegment(fileName(key));
	}

	/** Keeps letters and digits, encodes everything else, so any name gives a safe file name. */
	static String fileName(String key)
	{
		StringBuilder sb = new StringBuilder();
		for (char c : key.toLowerCase(Locale.ROOT).toCharArray())
		{
			if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))
			{
				sb.append(c);
			}
			else
			{
				sb.append('_').append(String.format("%04x", (int) c));
			}
		}
		return sb.append(".jsonl").toString();
	}

	// ------------------------------------------------------------------ loading

	List<Loaded> load(long account, int recent)
	{
		migrateLegacy(account);

		Index index = readIndex(account);
		List<Loaded> result = new ArrayList<>();
		for (Map.Entry<String, IndexEntry> e : index.conversations.entrySet())
		{
			Loaded l = new Loaded();
			l.key = e.getKey();
			l.name = e.getValue().name;
			l.previousNames = e.getValue().previousNames != null ? e.getValue().previousNames : Collections.emptyList();
			l.icon = e.getValue().icon;
			Deque<SavedMessage> tail = new ArrayDeque<>();
			l.total = readTail(file(account, e.getKey()), recent, tail);
			l.recent = new ArrayList<>(tail);
			result.add(l);
		}
		return result;
	}

	/**
	 * Reads the newest {@code count} messages into {@code out}.
	 *
	 * @return the total number of messages in the file
	 */
	private int readTail(Filepath file, int count, Deque<SavedMessage> out)
	{
		if (!file.exists())
		{
			return 0;
		}
		int total = 0;
		try (BufferedReader reader = file.openBufferedReader())
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				SavedMessage m = parse(line);
				if (m == null)
				{
					continue;
				}
				total++;
				out.addLast(m);
				if (out.size() > count)
				{
					out.removeFirst();
				}
			}
		}
		catch (IOException e)
		{
			log.warn("Unable to read PM history", e);
		}
		return total;
	}

	/**
	 * Messages older than the newest {@code skipNewest}, at most {@code count} of them, oldest first.
	 */
	List<SavedMessage> readOlder(long account, String key, int skipNewest, int count)
	{
		List<SavedMessage> all = readAll(account, key);
		int end = Math.max(0, all.size() - skipNewest);
		int start = Math.max(0, end - count);
		return new ArrayList<>(all.subList(start, end));
	}

	List<SavedMessage> readAll(long account, String key)
	{
		Filepath file = file(account, key);
		List<SavedMessage> all = new ArrayList<>();
		if (!file.exists())
		{
			return all;
		}
		try (BufferedReader reader = file.openBufferedReader())
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				SavedMessage m = parse(line);
				if (m != null)
				{
					all.add(m);
				}
			}
		}
		catch (IOException e)
		{
			log.warn("Unable to read PM history", e);
		}
		return all;
	}

	@Nullable
	private SavedMessage parse(String line)
	{
		if (line.isEmpty())
		{
			return null;
		}
		try
		{
			SavedMessage m = gson.fromJson(line, SavedMessage.class);
			return m != null && m.x != null ? m : null;
		}
		catch (JsonSyntaxException e)
		{
			// A half-written last line after a crash; skip it
			return null;
		}
	}

	/**
	 * Standardized names of conversations with a message containing {@code query} (case-insensitive).
	 */
	Set<String> search(long account, String query)
	{
		Set<String> hits = new HashSet<>();
		String q = query.toLowerCase(Locale.ROOT);
		for (String key : readIndex(account).conversations.keySet())
		{
			for (SavedMessage m : readAll(account, key))
			{
				if (m.x.toLowerCase(Locale.ROOT).contains(q))
				{
					hits.add(key);
					break;
				}
			}
		}
		return hits;
	}

	// ------------------------------------------------------------------ writing

	void append(long account, String key, SavedMessage message)
	{
		try
		{
			dir(account).createDirectories();
			try (BufferedWriter writer = file(account, key).openBufferedWriter(StandardOpenOption.CREATE, StandardOpenOption.APPEND))
			{
				writer.write(gson.toJson(message));
				writer.newLine();
			}
		}
		catch (IOException e)
		{
			log.warn("Unable to save PM", e);
		}
	}

	/** Replaces a conversation's whole file (for merges and trimming). */
	void rewrite(long account, String key, List<SavedMessage> messages)
	{
		try
		{
			dir(account).createDirectories();
			Filepath tmp = dir(account).joinSegment(fileName(key) + ".tmp");
			try (BufferedWriter writer = tmp.openBufferedWriter())
			{
				for (SavedMessage m : messages)
				{
					writer.write(gson.toJson(m));
					writer.newLine();
				}
			}
			tmp.moveTo(file(account, key), StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException e)
		{
			log.warn("Unable to rewrite PM history", e);
		}
	}

	/** Deletes saved messages older than {@code cutoff} from every conversation of the account. */
	void prune(long account, long cutoff)
	{
		for (String key : readIndex(account).conversations.keySet())
		{
			List<SavedMessage> all = readAll(account, key);
			List<SavedMessage> kept = new ArrayList<>();
			for (SavedMessage m : all)
			{
				if (m.t >= cutoff)
				{
					kept.add(m);
				}
			}
			if (kept.isEmpty())
			{
				deleteConversation(account, key);
			}
			else if (kept.size() < all.size())
			{
				rewrite(account, key, kept);
			}
		}
	}

	/** Keeps only the newest {@code keep} messages of a conversation. */
	void trim(long account, String key, int keep)
	{
		List<SavedMessage> all = readAll(account, key);
		if (all.size() > keep)
		{
			rewrite(account, key, all.subList(all.size() - keep, all.size()));
		}
	}

	/** Moves everything from {@code fromKey} into {@code toKey} (a friend changed name). */
	void mergeInto(long account, String fromKey, String toKey)
	{
		List<SavedMessage> from = readAll(account, fromKey);
		if (from.isEmpty())
		{
			return;
		}
		List<SavedMessage> merged = new ArrayList<>(readAll(account, toKey));
		Set<String> seen = new HashSet<>();
		for (SavedMessage m : merged)
		{
			seen.add(id(m));
		}
		for (SavedMessage m : from)
		{
			if (seen.add(id(m)))
			{
				merged.add(m);
			}
		}
		merged.sort((a, b) -> Long.compare(a.t, b.t));
		rewrite(account, toKey, merged);
		deleteConversation(account, fromKey);
	}

	static String id(SavedMessage m)
	{
		return m.t + "|" + m.o + "|" + m.x;
	}

	void saveIndex(long account, Index index)
	{
		try
		{
			dir(account).createDirectories();
			Filepath tmp = dir(account).joinSegment("index.json.tmp");
			try (BufferedWriter writer = tmp.openBufferedWriter())
			{
				gson.toJson(index, writer);
			}
			tmp.moveTo(dir(account).joinSegment("index.json"), StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException e)
		{
			log.warn("Unable to save PM history index", e);
		}
	}

	private Index readIndex(long account)
	{
		Filepath file = dir(account).joinSegment("index.json");
		if (file.exists())
		{
			try (BufferedReader reader = file.openBufferedReader())
			{
				Index index = gson.fromJson(reader, Index.class);
				if (index != null && index.conversations != null)
				{
					return index;
				}
			}
			catch (IOException | JsonSyntaxException e)
			{
				log.warn("Unable to read PM history index", e);
			}
		}
		return new Index();
	}

	void deleteConversation(long account, String key)
	{
		try
		{
			file(account, key).deleteIfExists();
		}
		catch (IOException e)
		{
			log.warn("Unable to delete PM history", e);
		}
	}

	void deleteAll(long account)
	{
		try
		{
			Filepath dir = dir(account);
			if (dir.exists())
			{
				dir.deleteRecursively();
			}
			root.joinSegment("history-" + account + ".json").deleteIfExists();
		}
		catch (IOException e)
		{
			log.warn("Unable to delete PM history", e);
		}
	}

	// ------------------------------------------------------------------ migration

	/**
	 * Converts the old single history-[account].json file (first versions of the plugin) into the new
	 * format, then renames it so it is only migrated once.
	 */
	private void migrateLegacy(long account)
	{
		Filepath legacy = root.joinSegment("history-" + account + ".json");
		if (!legacy.exists())
		{
			return;
		}

		LegacyHistory old;
		try (BufferedReader reader = legacy.openBufferedReader())
		{
			old = gson.fromJson(reader, LegacyHistory.class);
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Unable to read old PM history", e);
			return;
		}

		Index index = readIndex(account);
		if (old != null && old.conversations != null)
		{
			for (LegacyConversation c : old.conversations)
			{
				if (c.name == null || c.name.isEmpty())
				{
					continue;
				}
				String key = net.runelite.client.util.Text.standardize(c.name);
				IndexEntry entry = index.conversations.computeIfAbsent(key, k -> new IndexEntry());
				entry.name = c.name;
				if (c.previousNames != null)
				{
					for (String n : c.previousNames)
					{
						if (!entry.previousNames.contains(n))
						{
							entry.previousNames.add(n);
						}
					}
				}
				if (c.messages != null && !c.messages.isEmpty())
				{
					List<SavedMessage> merged = new ArrayList<>(readAll(account, key));
					Set<String> seen = new HashSet<>();
					merged.forEach(m -> seen.add(id(m)));
					for (SavedMessage m : c.messages)
					{
						if (m != null && m.x != null && seen.add(id(m)))
						{
							merged.add(m);
						}
					}
					merged.sort((a, b) -> Long.compare(a.t, b.t));
					rewrite(account, key, merged);
				}
			}
		}
		saveIndex(account, index);

		try
		{
			legacy.moveTo(root.joinSegment("history-" + account + ".json.migrated"), StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException e)
		{
			log.warn("Unable to rename old PM history", e);
		}
	}
}
