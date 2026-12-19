package ink.myumoon.portholequest.client.sync;

public record QuestAction(Type type, long targetId) {
    public sealed interface State permits Progress, Claimed, Pinned {}
    public record Progress(long value, boolean completed) implements State {}
    public record Claimed(boolean value) implements State {}
    public record Pinned(boolean value) implements State {}

    public enum Type { SUBMIT_TASK, CLAIM_REWARD, TOGGLE_TRACKING }
}
