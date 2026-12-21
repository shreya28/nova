package app.nova.agents.domain;

/** Shared vocabulary of the agents module. */
public final class AgentTypes {

    private AgentTypes() {}

    /**
     * READ runs straight away on the user's own data. WRITE never runs without the user's approval.
     * There is no level for moving money, connecting accounts or sharing data: no such tool exists.
     */
    public enum Permission { READ, WRITE, UNKNOWN }

    public enum RunStatus { RUNNING, COMPLETED, WAITING_APPROVAL, FAILED }

    public enum StepStatus { DONE, AWAITING_APPROVAL, BLOCKED, FAILED }

    public enum ApprovalStatus { PENDING, EXECUTING, EXECUTED, REJECTED, EXPIRED, FAILED }
}
