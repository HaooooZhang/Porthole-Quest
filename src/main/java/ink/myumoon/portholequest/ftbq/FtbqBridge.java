package ink.myumoon.portholequest.ftbq;

import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.util.client.ClientTextComponentUtils;
import dev.ftb.mods.ftblibrary.util.client.ImageComponent;
import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import dev.ftb.mods.ftbquests.quest.Chapter;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.Task;
import dev.ftb.mods.ftbquests.quest.task.ItemTask;
import dev.ftb.mods.ftbquests.quest.task.KillTask;
import dev.ftb.mods.ftbquests.quest.task.ObservationTask;
import dev.ftb.mods.ftbquests.quest.reward.Reward;
import dev.ftb.mods.ftbquests.quest.reward.RewardAutoClaim;
import dev.ftb.mods.ftbquests.quest.reward.RewardClaimType;
import dev.ftb.mods.ftbquests.util.component.FluidContentLine;
import dev.ftb.mods.ftbquests.util.component.ImageContentLine;
import dev.ftb.mods.ftbquests.util.component.ItemContentLine;
import dev.ftb.mods.ftbquests.util.component.PageBreakContentLine;
import dev.ftb.mods.ftbquests.util.component.TextContentLine;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.client.sync.ClientOrders;
import ink.myumoon.portholequest.model.QuestLogReadResult;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import ink.myumoon.portholequest.model.QuestFlowchartLayout.Shape;
import ink.myumoon.portholequest.model.QuestFlowchartLayout.Vertex;
import ink.myumoon.portholequest.model.ChapterEntryOrder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import ink.myumoon.portholequest.client.sync.QuestAction;
import java.util.List;
import java.util.UUID;

import static ink.myumoon.portholequest.model.QuestLogReadResult.State;

/** Physical-client adapter in the integration package. Never load from a common/server entrypoint. */
public final class FtbqBridge {
    private ClientQuestFile observedFile;
    private long fileGeneration;

    public long fileGeneration() {
        return fileGeneration;
    }

    public boolean hasCurrentContext(QuestLogSnapshot snapshot) {
        if (!Minecraft.getInstance().isSameThread() || Minecraft.getInstance().player == null
                || !ClientQuestFile.exists() || ClientQuestFile.INSTANCE != observedFile
                || snapshot.fileGeneration() != fileGeneration) return false;
        TeamData data = registeredTeam(observedFile);
        return data != null && !data.isLocked() && snapshot.teamId().equals(data.getTeamId());
    }

    private static TeamData registeredTeam(ClientQuestFile file) {
        TeamData data = file.selfTeamData;
        // The temporary team created by onReplaced has yet to be registered by syncTeamData.
        return data != null && data.getFile() == file && file.getNullableTeamData(data.getTeamId()) == data
                ? data : null;
    }

    public record LayoutSession(long generation, UUID team, UUID player) {}

    public LayoutSession layoutSession() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getConnection() == null || !ClientQuestFile.exists()) return null;
        if (observedFile != ClientQuestFile.INSTANCE) {
            observedFile = ClientQuestFile.INSTANCE;
            fileGeneration++;
        }
        UUID team = currentTeam();
        return team == null ? null : new LayoutSession(fileGeneration, team, mc.player.getUUID());
    }

    public List<Long> layoutChapters() {
        var ids = new ArrayList<Long>();
        for (var group : observedFile.getChapterGroups()) if (group.isValid()) {
            for (var chapter : group.getChapters()) if (chapter.isValid()) ids.add(chapter.id);
        }
        return ids;
    }

    /** Read structural IDs only, before applying player-specific visibility. */
    public Shape layoutShape(long chapterId) {
        Chapter chapter = observedFile.getChapter(chapterId);
        if (chapter == null || !chapter.isValid()) return new Shape(chapterId, List.of());
        var definitions = new ArrayList<ChapterEntryOrder.Definition>();
        for (Quest quest : chapter.getQuests()) if (quest.isValid()) definitions.add(definition(quest.id, quest));
        for (var link : chapter.getQuestLinks()) if (link.isValid()) {
            link.getQuest().filter(Quest::isValid).ifPresent(q -> definitions.add(definition(link.id, q)));
        }
        var ids = new java.util.LinkedHashSet<Long>();
        for (var def : ChapterEntryOrder.sort(definitions)) ids.add(def.questId());
        var members = java.util.Set.copyOf(ids);
        for (long id : List.copyOf(ids)) {
            Quest q = observedFile.getQuest(id);
            if (q == null) continue;
            q.streamDependencies().filter(Quest.class::isInstance).forEach(dep -> ids.add(dep.id));
            q.getDependants().stream().filter(Quest.class::isInstance).map(dep -> dep.id).sorted().forEach(ids::add);
        }
        var vertices = new ArrayList<Vertex>();
        for (long id : ids) {
            Quest q = observedFile.getQuest(id);
            if (q == null || !q.isValid()) continue;
            vertices.add(new Vertex(id, members.contains(id),
                    q.streamDependencies().filter(Quest.class::isInstance).map(dep -> dep.id).filter(ids::contains).toList(),
                    q.getDependants().stream().filter(Quest.class::isInstance).map(dep -> dep.id)
                            .filter(ids::contains).sorted().toList()));
        }
        return new Shape(chapterId, vertices);
    }

    public UUID currentTeam() {
        if (!ClientQuestFile.exists() || observedFile != ClientQuestFile.INSTANCE) return null;
        TeamData data = registeredTeam(observedFile);
        return data == null || data.isLocked() ? null : data.getTeamId();
    }

    public QuestAction.State readAction(QuestAction action) {
        if (currentTeam() == null || Minecraft.getInstance().player == null) return null;
        TeamData data = registeredTeam(observedFile);
        long id = action.targetId();
        return switch (action.type()) {
            case SUBMIT_TASK -> {
                Task task = observedFile.getTask(id);
                yield task == null || !task.isValid() ? null
                        : new QuestAction.Progress(data.getProgress(task), data.isCompleted(task));
            }
            case CLAIM_REWARD -> {
                Reward reward = observedFile.getReward(id);
                yield reward == null || !reward.isValid() || data.isRewardBlocked(reward)
                        || reward.getAutoClaimType() == RewardAutoClaim.INVISIBLE ? null
                        : new QuestAction.Claimed(data.getClaimType(Minecraft.getInstance().player.getUUID(), reward)
                                == RewardClaimType.CLAIMED);
            }
            case TOGGLE_TRACKING -> {
                Quest quest = observedFile.getQuest(id);
                yield quest == null || !quest.isValid() || !quest.isVisible(data) ? null
                        : new QuestAction.Pinned(ClientQuestFile.isQuestPinned(id));
            }
        };
    }

    public QuestLogReadResult capture() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            throw new IllegalStateException("Read FTBQ client state on the client thread");
        }
        if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null) {
            reset();
            return QuestLogReadResult.unavailable(State.NO_WORLD);
        }
        if (!ClientQuestFile.exists()) {
            reset();
            return QuestLogReadResult.unavailable(State.MISSING_QUESTS);
        }
        ClientQuestFile file = ClientQuestFile.INSTANCE;
        if (file != observedFile) {
            observedFile = file;
            fileGeneration++;
        }
        TeamData data = registeredTeam(file);
        if (data == null) return QuestLogReadResult.unavailable(State.LOADING_TEAM);
        if (data.isLocked()) return QuestLogReadResult.unavailable(State.LOCKED);

        UUID playerId = minecraft.player.getUUID();
        var groups = new ArrayList<QuestLogSnapshot.Group>();
        var chapterHeaders = new HashMap<Long, QuestLogSnapshot.ChapterHeader>();
        var questHeaders = new HashMap<Long, QuestLogSnapshot.QuestHeader>();
        int groupIndex = 0;
        for (var group : file.getChapterGroups()) {
            int fileOrder = groupIndex++;
            if (!group.isValid() || !group.isVisible(data)) continue;
            var chapters = new ArrayList<QuestLogSnapshot.Chapter>();
            for (Chapter chapter : group.getVisibleChapters(data)) {
                // Editor privileges must not reveal content hidden from the journal's player view.
                if (!chapter.isValid() || !chapter.isVisible(data) || !chapter.hasAnyVisibleChildren()) continue;
                var definitions = new ArrayList<ChapterEntryOrder.Definition>();
                var visibleEntries = new HashMap<Long, QuestLogSnapshot.Entry>();
                for (Quest quest : chapter.getQuests()) {
                    if (!quest.isValid()) continue;
                    definitions.add(definition(quest.id, quest));
                    if (quest.isVisible(data)) {
                        visibleEntries.put(quest.id, entry(quest.id, chapter.id, quest, false, data, playerId));
                    }
                }
                for (var link : chapter.getQuestLinks()) {
                    if (!link.isValid()) continue;
                    link.getQuest().filter(Quest::isValid).ifPresent(quest -> {
                        definitions.add(definition(link.id, quest));
                        if (link.isVisible(data) && quest.isVisible(data)) {
                            visibleEntries.put(link.id, entry(link.id, chapter.id, quest, true, data, playerId));
                        }
                    });
                }
                var automatic = ChapterEntryOrder.sort(definitions).stream()
                        .map(definition -> visibleEntries.get(definition.entryId()))
                        .filter(java.util.Objects::nonNull).toList();
                if (!automatic.isEmpty()) {
                    var override = ClientOrders.get(chapter.id);
                    var entries = override == null ? automatic : ChapterEntryOrder.resolve(
                            automatic.stream().map(QuestLogSnapshot.Entry::entryId).toList(), override)
                            .stream().map(visibleEntries::get).toList();
                    chapters.add(new QuestLogSnapshot.Chapter(chapter.id, group.id,
                            chapter.getTitle().getString(), entries));
                    chapterHeaders.put(chapter.id, new QuestLogSnapshot.ChapterHeader(
                            String.join("\n", chapter.getRawSubtitle()), chapter.getIcon().getJson().toString(),
                            data.isStarted(chapter), data.isCompleted(chapter)));
                    // Graph tie-breaking must remain independent of the reading order.
                    for (var entry : automatic) {
                        if (questHeaders.containsKey(entry.questId())) continue;
                        Quest quest = file.getQuest(entry.questId());
                        if (quest == null) continue;
                        // Native QuestButton exposes subtitle in its Tooltip independently of description hiding.
                        // The D3 detail snapshot applies hideTextUntilComplete to the body below.
                        boolean nonBinary = quest.getTasks().size() > 1
                                || quest.getTasks().stream().anyMatch(task -> task.getMaxProgress() > 1);
                        boolean detailsAvailable = !quest.hideDetailsUntilStartable() || data.canStartTasks(quest);
                        questHeaders.put(quest.id, new QuestLogSnapshot.QuestHeader(
                                quest.getSubtitle().getString(),
                                detailsAvailable,
                                QuestLogSnapshot.hasIntermediateProgress(entry.started(), entry.completed(),
                                        entry.progressPercent(), nonBinary)));
                    }
                }
            }
            if (!chapters.isEmpty()) {
                Component title = group.isDefaultGroup()
                        ? Component.translatable("ui.portholequest.group.general")
                        : group.getTitle();
                groups.add(new QuestLogSnapshot.Group(group.id, title.getString(), fileOrder, chapters));
            }
        }
        return QuestLogReadResult.ready(new QuestLogSnapshot(fileGeneration, data.getTeamId(), file.isPauseGame(), groups,
                chapterHeaders, questHeaders, Map.of(), file.getTitle().getString(), file.getIcon().getJson().toString()));
    }

    /** Populate only the selected page, keeping the immutable list projection shared. */
    public QuestLogSnapshot readPage(QuestLogSnapshot list, long questId) {
        if (!hasCurrentContext(list)) return null;
        var header = list.questHeaders().get(questId);
        if (header == null) return list;
        Quest quest = observedFile.getQuest(questId);
        TeamData data = registeredTeam(observedFile);
        if (quest == null || !quest.isValid() || !quest.isVisible(data)) return null;
        boolean permitted = !quest.hideDetailsUntilStartable() || data.canStartTasks(quest);
        if (permitted != header.detailsAvailable()) return null;
        return new QuestLogSnapshot(list.fileGeneration(), list.teamId(), list.pauseGame(), list.groups(),
                list.chapterHeaders(), list.questHeaders(), permitted ? Map.of(questId,
                        detail(quest, data, Minecraft.getInstance().player.getUUID())) : Map.of(),
                list.bookTitle(), list.bookIconJson(), List.of(), quest.getIcon().getJson().toString());
    }

    /** Match the layout's one-hop selection, preserving global order and QuestLink deduplication. */
    public QuestLogSnapshot readGraph(QuestLogSnapshot list, long chapterId) {
        if (!hasCurrentContext(list)) return null;
        var selected = new HashSet<Long>();
        for (var group : list.groups()) for (var chapter : group.chapters()) {
            if (chapter.id() != chapterId) continue;
            for (var entry : chapter.entries()) {
                Quest quest = observedFile.getQuest(entry.questId());
                if (quest == null) continue;
                selected.add(quest.id);
                quest.streamDependencies().filter(Quest.class::isInstance).forEach(q -> selected.add(q.id));
                quest.getDependants().stream().filter(Quest.class::isInstance).forEach(q -> selected.add(q.id));
            }
        }
        var data = registeredTeam(observedFile);
        var nodes = new ArrayList<QuestLogSnapshot.GraphQuest>();
        var seen = new HashSet<Long>();
        for (var group : list.groups()) for (var chapter : group.chapters()) {
            for (var entry : chapter.entries()) {
                if (!seen.add(entry.questId()) || !selected.contains(entry.questId())) continue;
                Quest quest = observedFile.getQuest(entry.questId());
                if (quest == null || !quest.isValid() || !quest.isVisible(data)) continue;
                nodes.add(graphQuest(quest, chapter.id(), group.id(), entry,
                        !quest.hideDetailsUntilStartable() || data.canStartTasks(quest), data, seen.size() - 1));
            }
        }
        return new QuestLogSnapshot(list.fileGeneration(), list.teamId(), list.pauseGame(), list.groups(),
                list.chapterHeaders(), list.questHeaders(), list.questDetails(), list.bookTitle(), list.bookIconJson(), nodes);
    }

    private static QuestLogSnapshot.QuestDetail detail(Quest quest, TeamData data, UUID playerId) {
        boolean hideText = quest.getHideTextUntilComplete().get(quest.getChapter().isHideTextUntilComplete())
                && !data.isCompleted(quest);
        var rawDescription = quest.getRawDescription();
        boolean paginated = rawDescription.stream().anyMatch("{@pagebreak}"::equals);
        boolean complexDescription = rawDescription.stream().anyMatch(line ->
                line.contains("{image:") || line.contains("{@image:") || line.contains("{click:")
                        || line.contains("{@link:") || line.contains("{@quest:"));
        var descriptionPages = new ArrayList<QuestLogSnapshot.DescriptionPage>();
        var descriptionLines = new ArrayList<String>();
        if (!hideText) {
            var descriptionContent = quest.getDescription();
            paginated = descriptionContent.stream().anyMatch(PageBreakContentLine.class::isInstance);
            complexDescription |= descriptionContent.stream().anyMatch(ImageContentLine.class::isInstance);
            for (var pageIndex : quest.buildDescriptionIndex()) {
                var pageParts = new ArrayList<QuestLogSnapshot.DescriptionPart>();
                boolean previousLineWasImage = false;
                for (int i = pageIndex.getFirst(); i <= pageIndex.getSecond() && i < descriptionContent.size(); i++) {
                    var line = descriptionContent.get(i);
                    var lineParts = new ArrayList<QuestLogSnapshot.DescriptionPart>();
                    Component source = switch (line) {
                        case TextContentLine text -> parseDescriptionComponent(text.getComponent());
                        case ItemContentLine item -> item.getResource().getHoverName();
                        case FluidContentLine fluid -> fluid.getResource().getFluid().getFluidType().getDescription();
                        default -> null;
                    };
                    if (line instanceof ImageContentLine image) {
                        lineParts.add(QuestLogSnapshot.DescriptionPart.image(
                                descriptionImageJson(() -> Icon.getIcon(image.getResource()), quest.id),
                                image.getWidth(), image.getHeight(), image.getAlign().name(), image.isFit()));
                    } else if (source != null) {
                        appendDescriptionParts(source, lineParts, Style.EMPTY, quest.id);
                    }
                    int firstImage = -1;
                    for (int partIndex = 0; partIndex < lineParts.size(); partIndex++) {
                        if (lineParts.get(partIndex).kind() == QuestLogSnapshot.DescriptionPart.Kind.IMAGE) {
                            firstImage = partIndex;
                            break;
                        }
                    }
                    boolean containsImage = firstImage >= 0;
                    if (containsImage) {
                        QuestLogSnapshot.DescriptionPart image = lineParts.get(firstImage);
                        lineParts.clear();
                        lineParts.add(image);
                    }
                    if (!containsImage && source != null && source.getString().isBlank() && lineParts.isEmpty()) {
                        lineParts.add(QuestLogSnapshot.DescriptionPart.text(
                                new com.google.gson.JsonPrimitive("").toString()));
                    }
                    if (lineParts.isEmpty()) continue;
                    if (!pageParts.isEmpty() && !previousLineWasImage && !containsImage) {
                        pageParts.add(QuestLogSnapshot.DescriptionPart.text(
                                new com.google.gson.JsonPrimitive("\n").toString()));
                    }
                    descriptionLines.add(source == null ? "" : source.getString());
                    pageParts.addAll(lineParts);
                    previousLineWasImage = containsImage;
                }
                descriptionPages.add(new QuestLogSnapshot.DescriptionPage(pageParts));
            }
        }
        var description = descriptionPages.isEmpty() ? new QuestLogSnapshot.Description(List.of())
                : new QuestLogSnapshot.Description(descriptionPages);

        var tasks = new ArrayList<QuestLogSnapshot.TaskDetail>();
        boolean sequential = quest.getRequireSequentialTasks();
        for (Task task : quest.getTasks()) {
            boolean completed = data.isCompleted(task);
            String typeTitle = task.getType().getDisplayName().getString();
            String title = task.getTitle().getString();
            if (title.isBlank()) title = typeTitle;
            boolean canSubmit = task.isValid() && data.canStartTasks(quest) && !completed;
            if (task instanceof ItemTask itemTask && itemTask.isTaskScreenOnly()) canSubmit = false;
            tasks.add(new QuestLogSnapshot.TaskDetail(task.id, task.getType().getTypeId().toString(), typeTitle, title,
                    task.getAltIcon().getJson().toString(), data.getProgress(task), task.getMaxProgress(), completed,
                    task.isOptionalForProgression(data), task.autoSubmitOnPlayerTick() > 0, task.hideProgressNumbers(),
                    task.consumesResources(), taskAction(task), canSubmit));
            // This mirrors ViewQuestPanel: sequential quests expose the first
            // unfinished task and do not leak later conditions into the journal.
            if (sequential && !completed) break;
        }

        var rewards = new ArrayList<QuestLogSnapshot.RewardDetail>();
        for (Reward reward : quest.getRewards()) {
            RewardAutoClaim autoClaim = reward.getAutoClaimType();
            if (autoClaim == RewardAutoClaim.INVISIBLE || data.isRewardBlocked(reward)) continue;
            RewardClaimType claimType = data.getClaimType(playerId, reward);
            QuestLogSnapshot.RewardState state = switch (claimType) {
                case CAN_CLAIM -> QuestLogSnapshot.RewardState.CAN_CLAIM;
                case CLAIMED -> QuestLogSnapshot.RewardState.CLAIMED;
                default -> QuestLogSnapshot.RewardState.CANT_CLAIM;
            };
            String typeTitle = reward.getType().getDisplayName().getString();
            String title = reward.getTitle().getString();
            if (title.isBlank()) title = typeTitle;
            rewards.add(new QuestLogSnapshot.RewardDetail(reward.id, reward.getType().getTypeId().toString(),
                    typeTitle, title, reward.getAltIcon().getJson().toString(), state, autoClaim.name(),
                    reward.getButtonText()));
        }
        return new QuestLogSnapshot.QuestDetail(descriptionLines, hideText, complexDescription, paginated,
                description, tasks, rewards);
    }

    private static QuestLogSnapshot.TaskAction taskAction(Task task) {
        if (task.autoSubmitOnPlayerTick() > 0) return QuestLogSnapshot.TaskAction.AUTOMATIC;
        if (task instanceof ItemTask itemTask) {
            return itemTask.submitItemsOnInventoryChange() && !itemTask.isTaskScreenOnly()
                    ? QuestLogSnapshot.TaskAction.AUTOMATIC : QuestLogSnapshot.TaskAction.SUBMIT;
        }
        if (task instanceof KillTask || task instanceof ObservationTask) return QuestLogSnapshot.TaskAction.PASSIVE;
        return QuestLogSnapshot.TaskAction.SUBMIT;
    }

    private static Component parseDescriptionComponent(Component source) {
        MutableComponent result;
        if (source.getContents() instanceof PlainTextContents.LiteralContents literal) {
            result = Component.empty().withStyle(source.getStyle())
                    .append(ClientTextComponentUtils.parse(literal.text()));
        } else {
            result = MutableComponent.create(source.getContents()).withStyle(source.getStyle());
        }
        for (Component sibling : source.getSiblings()) result.append(parseDescriptionComponent(sibling));
        return result;
    }

    private static void appendDescriptionParts(Component component,
                                               List<QuestLogSnapshot.DescriptionPart> parts,
                                               Style inheritedStyle, long questId) {
        Style style = component.getStyle().applyTo(inheritedStyle);
        if (component.getContents() instanceof ImageComponent image) {
            parts.add(QuestLogSnapshot.DescriptionPart.image(descriptionImageJson(image::getImage, questId),
                    image.getWidth(), image.getHeight(), image.getAlign().name(), image.isFit()));
            return;
        } else if (!(component.getContents() instanceof PlainTextContents.LiteralContents literal)
                || !literal.text().isEmpty()) {
            MutableComponent leaf = MutableComponent.create(component.getContents()).withStyle(style);
            String componentJson;
            try {
                componentJson = Component.Serializer.toJson(leaf, Minecraft.getInstance().level.registryAccess());
            } catch (RuntimeException exception) {
                PortholeQuest.LOGGER.warn("Could not serialize FTBQ description component on quest {}", questId, exception);
                componentJson = new com.google.gson.JsonPrimitive(leaf.getString()).toString();
            }
            parts.add(QuestLogSnapshot.DescriptionPart.text(componentJson));
        }
        for (Component sibling : component.getSiblings()) {
            appendDescriptionParts(sibling, parts, style, questId);
        }
    }

    private static String descriptionImageJson(java.util.function.Supplier<Icon> image, long questId) {
        try {
            Icon icon = image.get();
            if (icon != null) return icon.getJson().toString();
        } catch (RuntimeException exception) {
            PortholeQuest.LOGGER.warn("Invalid FTBQ description image on quest {}", questId, exception);
        }
        return "{}";
    }

    private static ChapterEntryOrder.Definition definition(long entryId, Quest quest) {
        // Non-Quest dependencies still govern FTBQ unlocks, but do not create list rows.
        return new ChapterEntryOrder.Definition(entryId, quest.id,
                quest.streamDependencies().filter(Quest.class::isInstance).map(dependency -> dependency.id).toList());
    }

    private static QuestLogSnapshot.GraphQuest graphQuest(Quest quest, long chapterId, long groupId,
                                                          QuestLogSnapshot.Entry entry,
                                                          boolean detailsAvailable, TeamData data, int stableOrder) {
        var dependencies = quest.streamDependencies()
                .filter(Quest.class::isInstance)
                .map(Quest.class::cast)
                .filter(dependency -> dependency.isValid() && dependency.isVisible(data))
                .map(dependency -> dependency.id)
                .toList();
        var dependants = quest.getDependants().stream()
                .filter(Quest.class::isInstance)
                .map(Quest.class::cast)
                .filter(dependant -> dependant.isValid() && dependant.isVisible(data))
                .map(dependant -> dependant.id)
                .toList();
        return new QuestLogSnapshot.GraphQuest(quest.id, chapterId, groupId, quest.getTitle().getString(),
                quest.getIcon().getJson().toString(), detailsAvailable, entry.started(), entry.completed(),
                entry.canStart(), entry.progressPercent(), entry.unclaimedRewards(), entry.pinned(), stableOrder,
                dependencies, dependants, entry.state());
    }

    private static QuestLogSnapshot.Entry entry(long entryId, long chapterId, Quest quest,
                                                 boolean link, TeamData data, UUID playerId) {
        boolean started = data.isStarted(quest);
        boolean completed = data.isCompleted(quest);
        boolean canStart = data.canStartTasks(quest);
        boolean unclaimedRewards = data.hasUnclaimedRewards(playerId, quest);
        var state = QuestLogSnapshot.QuestState.from(started, completed, canStart, unclaimedRewards);
        return new QuestLogSnapshot.Entry(entryId, quest.id, chapterId,
                quest.getTitle().getString(), link, started, completed, canStart,
                data.getRelativeProgress(quest), unclaimedRewards,
                ClientQuestFile.isQuestPinned(quest.id), state);
    }

    public void reset() {
        observedFile = null;
    }
}
