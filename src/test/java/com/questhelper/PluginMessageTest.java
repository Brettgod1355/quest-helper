/*
 * Copyright (c) 2026, Brettgod1355 <https://github.com/Brettgod1355>
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
 * ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.questhelper;

import com.google.inject.testing.fieldbinder.Bind;
import com.questhelper.managers.QuestBankManager;
import com.questhelper.managers.QuestManager;
import com.questhelper.panel.QuestHelperPanel;
import com.questhelper.panel.QuestSelectPanel;
import com.questhelper.questhelpers.QuestHelper;
import com.questhelper.questinfo.QuestHelperQuest;
import com.questhelper.questinfo.QuestVarPlayer;
import com.questhelper.questinfo.QuestVarbits;
import net.runelite.api.GameState;
import net.runelite.api.QuestState;
import net.runelite.api.WorldType;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.events.PluginMessage;
import net.runelite.client.game.SkillIconManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.inject.Inject;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PluginMessageTest extends MockedTest
{
	@Bind
	private final QuestBankManager questBankManager = mock(QuestBankManager.class);

	@Bind
	private final SkillIconManager skillIconManager = mock(SkillIconManager.class);

	@Inject
	private QuestManager questManager;

	private QuestHelperPanel panel;

	/** Tasks for the client thread that asked to be tried again. */
	private final List<BooleanSupplier> waitingTasks = new ArrayList<>();

	@BeforeEach
	public void setup() throws Exception
	{
		when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
		when(client.isClientThread()).thenReturn(true);
		when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
		when(skillIconManager.getSkillImage(any(), anyBoolean()))
			.thenReturn(new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB));
		doAnswer(invocation ->
		{
			((Runnable) invocation.getArgument(0)).run();
			return null;
		}).when(clientThread).invokeLater(any(Runnable.class));
		doAnswer(invocation ->
		{
			BooleanSupplier task = invocation.getArgument(0);
			if (!task.getAsBoolean())
			{
				waitingTasks.add(task);
			}
			return null;
		}).when(clientThread).invokeLater(any(BooleanSupplier.class));

		for (QuestHelperQuest quest : QuestHelperQuest.values())
		{
			QuestHelper questHelper = quest.getQuestHelper();
			injector.injectMembers(questHelper);
			questHelper.setInjector(injector);
			questHelper.setQuest(quest);
			questHelper.setConfig(questHelperConfig);
			questHelper.setQuestHelperPlugin(questHelperPlugin);
		}

		questManager.setupRequirements();

		SwingUtilities.invokeAndWait(() -> panel = new QuestHelperPanel(questHelperPlugin, questManager, configManager));
		questManager.startUp(panel);
		var panelField = QuestHelperPlugin.class.getDeclaredField("panel");
		panelField.setAccessible(true);
		panelField.set(questHelperPlugin, panel);
	}

	private void post(String name, Map<String, Object> data) throws Exception
	{
		questHelperPlugin.onPluginMessage(new PluginMessage("questhelper", name, data));
		waitForSwing();
	}

	private void start(String quest) throws Exception
	{
		post("start", Map.of("quest", quest, "source", "Test Plugin"));
	}

	private void open(String quest) throws Exception
	{
		post("open", Map.of("quest", quest));
	}

	private void waitForSwing() throws Exception
	{
		// Work on the Swing thread may queue more of it
		for (int i = 0; i < 3; i++)
		{
			SwingUtilities.invokeAndWait(() -> {});
		}
	}

	private QuestHelperQuest selected()
	{
		return questManager.getSelectedQuest() == null ? null : questManager.getSelectedQuest().getQuest();
	}

	private void showInList(QuestHelperQuest... quests) throws Exception
	{
		List<QuestHelper> questHelpers = new ArrayList<>();
		Arrays.stream(quests).forEach(quest -> questHelpers.add(quest.getQuestHelper()));
		SwingUtilities.invokeAndWait(() -> panel.refresh(questHelpers, false, Collections.emptyMap()));
	}

	/** The quests with a row in the sidebar's quest list, or none if the list isn't what the sidebar is showing. */
	private List<QuestHelperQuest> shownRows()
	{
		List<QuestHelperQuest> rows = new ArrayList<>();
		collectRows(panel, rows);
		return rows;
	}

	private void collectRows(Container container, List<QuestHelperQuest> rows)
	{
		for (Component component : container.getComponents())
		{
			if (!component.isVisible())
			{
				continue;
			}
			if (component instanceof QuestSelectPanel)
			{
				rows.add(((QuestSelectPanel) component).getQuestHelper().getQuest());
			}
			else if (component instanceof Container)
			{
				collectRows((Container) component, rows);
			}
		}
	}

	@Test
	void startStartsTheQuestAndSaysWhoAsked() throws Exception
	{
		start("Cook's Assistant");

		assertEquals(QuestHelperQuest.COOKS_ASSISTANT, selected());
		var message = ArgumentCaptor.forClass(QueuedMessage.class);
		verify(chatMessageManager).queue(message.capture());
		assertEquals("Quest Helper for Cook's Assistant started, requested by Test Plugin.",
			message.getValue().getRuneLiteFormattedMessage());
	}

	@Test
	void startIgnoresMessagesItCannotUse() throws Exception
	{
		start("Not a quest");
		post("start", Map.of("quest", "Cook's Assistant"));
		post("start", Map.of("source", "Test Plugin"));
		post("start", Map.of("quest", 1, "source", "Test Plugin"));
		post("other", Map.of("quest", "Cook's Assistant", "source", "Test Plugin"));
		questHelperPlugin.onPluginMessage(new PluginMessage("other", "start",
			Map.of("quest", "Cook's Assistant", "source", "Test Plugin")));
		questHelperPlugin.onPluginMessage(new PluginMessage("questhelper", "start"));

		assertNull(selected());
		verify(chatMessageManager, never()).queue(any());
	}

	@Test
	void startDoesNothingWhileLoggedOut() throws Exception
	{
		when(client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);

		start("Cook's Assistant");
		start("Shield of Arrav");

		assertNull(selected());
		verify(chatMessageManager, never()).queue(any());
		verify(client, never()).runScript(any(Object[].class));
	}

	@Test
	void messagesWaitUntilTheAreaHasLoaded() throws Exception
	{
		showInList(QuestHelperQuest.COOKS_ASSISTANT, QuestHelperQuest.SHEEP_SHEARER);
		when(client.getGameState()).thenReturn(GameState.LOADING);
		start("Cook's Assistant");
		open("Sheep Shearer");
		assertNull(selected());

		when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
		assertEquals(2, waitingTasks.size());
		for (BooleanSupplier task : waitingTasks)
		{
			assertTrue(task.getAsBoolean());
			waitForSwing();
		}
		assertEquals(QuestHelperQuest.COOKS_ASSISTANT, selected());
		assertEquals(List.of(QuestHelperQuest.SHEEP_SHEARER), shownRows());
	}

	@Test
	void startClearsTheSearchOpenMade() throws Exception
	{
		showInList(QuestHelperQuest.COOKS_ASSISTANT, QuestHelperQuest.SHEEP_SHEARER);
		open("Cook's Assistant");
		start("Cook's Assistant");
		questManager.shutDownQuest(false);
		waitForSwing();
		assertEquals(List.of(QuestHelperQuest.COOKS_ASSISTANT, QuestHelperQuest.SHEEP_SHEARER), shownRows());
	}

	@Test
	void startUsesTheGangThePlayerJoined() throws Exception
	{
		when(client.getVarpValue(QuestVarPlayer.QUEST_SHIELD_OF_ARRAV_STATE_146.getId())).thenReturn(3);
		for (int i = 0; i < 20; i++)
		{
			start("Shield of Arrav");
			assertEquals(QuestHelperQuest.SHIELD_OF_ARRAV_BLACK_ARM_GANG, selected());
			questManager.shutDownQuest(false);
		}

		when(client.getVarpValue(QuestVarPlayer.QUEST_SHIELD_OF_ARRAV_STATE_146.getId())).thenReturn(0);
		when(client.getVarpValue(QuestVarPlayer.QUEST_SHIELD_OF_ARRAV.getId())).thenReturn(9);
		for (int i = 0; i < 20; i++)
		{
			start("Shield of Arrav");
			assertEquals(QuestHelperQuest.SHIELD_OF_ARRAV_PHOENIX_GANG, selected());
			questManager.shutDownQuest(false);
		}
	}

	@Test
	void startUsesTheNextPartOfRecipeForDisaster() throws Exception
	{
		start("Recipe for Disaster");
		assertEquals(QuestHelperQuest.RECIPE_FOR_DISASTER_START, selected());
		questManager.shutDownQuest(false);

		when(client.getVarbitValue(QuestVarbits.QUEST_RECIPE_FOR_DISASTER.getId())).thenReturn(3);
		start("Recipe for Disaster");
		assertEquals(QuestHelperQuest.RECIPE_FOR_DISASTER_DWARF, selected());
		questManager.shutDownQuest(false);

		when(client.getVarbitValue(QuestVarbits.QUEST_RECIPE_FOR_DISASTER_DWARF.getId())).thenReturn(60);
		start("Recipe for Disaster");
		assertEquals(QuestHelperQuest.RECIPE_FOR_DISASTER_WARTFACE_AND_BENTNOZE, selected());
	}

	@Test
	void startKeepsThePartAlreadyRunning() throws Exception
	{
		when(client.getVarbitValue(QuestVarbits.QUEST_RECIPE_FOR_DISASTER.getId())).thenReturn(3);
		start("RFD - Evil Dave");
		start("Recipe for Disaster");
		assertEquals(QuestHelperQuest.RECIPE_FOR_DISASTER_EVIL_DAVE, selected());
	}

	@Test
	void openShowsTheQuestWithoutStartingIt() throws Exception
	{
		showInList(QuestHelperQuest.COOKS_ASSISTANT, QuestHelperQuest.SHEEP_SHEARER);

		open("Cook's Assistant");

		assertEquals(List.of(QuestHelperQuest.COOKS_ASSISTANT), shownRows());
		assertNull(selected());
		verify(clientToolbar).openPanel(any());
		verify(chatMessageManager, never()).queue(any());
	}

	@Test
	void openShowsAQuestThePlayersFiltersHide() throws Exception
	{
		showInList(QuestHelperQuest.DRAGON_SLAYER_II);
		open("Dragon Slayer I");
		assertTrue(shownRows().contains(QuestHelperQuest.DRAGON_SLAYER_I));

		// Opening it again, or another one, replaces the row
		open("Dragon Slayer I");
		assertTrue(shownRows().contains(QuestHelperQuest.DRAGON_SLAYER_I));
		open("Cook's Assistant");
		assertEquals(List.of(QuestHelperQuest.COOKS_ASSISTANT), shownRows());

		SwingUtilities.invokeAndWait(panel::emptyBar);
		assertEquals(List.of(QuestHelperQuest.DRAGON_SLAYER_II), shownRows());
	}

	@Test
	void openShowsEveryPartOfASplitQuest() throws Exception
	{
		showInList(QuestHelperQuest.COOKS_ASSISTANT, QuestHelperQuest.SHIELD_OF_ARRAV_PHOENIX_GANG,
			QuestHelperQuest.SHIELD_OF_ARRAV_BLACK_ARM_GANG, QuestHelperQuest.RECIPE_FOR_DISASTER_START,
			QuestHelperQuest.RECIPE_FOR_DISASTER_EVIL_DAVE);

		open("Shield of Arrav");
		assertEquals(List.of(QuestHelperQuest.SHIELD_OF_ARRAV_PHOENIX_GANG, QuestHelperQuest.SHIELD_OF_ARRAV_BLACK_ARM_GANG),
			shownRows());

		open("Recipe for Disaster");
		assertEquals(List.of(QuestHelperQuest.RECIPE_FOR_DISASTER_START, QuestHelperQuest.RECIPE_FOR_DISASTER_EVIL_DAVE),
			shownRows());
	}

	@Test
	void openShowsTheHelperIfItIsAlreadyRunning() throws Exception
	{
		showInList(QuestHelperQuest.COOKS_ASSISTANT, QuestHelperQuest.SHEEP_SHEARER);
		start("Cook's Assistant");

		open("Sheep Shearer");
		assertEquals(List.of(QuestHelperQuest.SHEEP_SHEARER), shownRows());
		assertEquals(QuestHelperQuest.COOKS_ASSISTANT, selected());

		open("Cook's Assistant");
		assertEquals(List.of(), shownRows());
		assertEquals(QuestHelperQuest.COOKS_ASSISTANT, selected());
	}

	@Test
	void openIgnoresAnUnknownQuest() throws Exception
	{
		open("Not a quest");
		post("open", Map.of());
		verify(clientToolbar, never()).openPanel(any());
	}

	@Test
	void openOnlyOpensTheSidebarWhileLoggedOut() throws Exception
	{
		when(client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);

		open("Shield of Arrav");

		verify(clientToolbar).openPanel(any());
		assertEquals(List.of(), shownRows());
		verify(client, never()).runScript(any(Object[].class));
	}

	@Test
	void everyQuestIsFoundByItsOwnName() throws Exception
	{
		for (QuestHelperQuest quest : QuestHelperQuest.values())
		{
			showInList();
			SwingUtilities.invokeAndWait(() -> panel.showQuest(quest.getQuestHelper(), QuestState.NOT_STARTED, quest.getName()));
			assertEquals(List.of(quest), shownRows());
		}
	}
}
