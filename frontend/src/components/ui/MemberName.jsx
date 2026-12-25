import "./MemberName.css";

export default function MemberName({ user, fallback = "", compact = false, showTeamLabel = false }) {
  const name = user?.displayName || user?.username || fallback;
  if (user?.memberType !== "ACTIVE_TEAM") return name;

  return (
    <span className={compact ? "member-name is-compact" : "member-name"}>
      <span className="member-name-text" title={compact ? name : undefined}>{name}</span>
      <svg className="member-crest" viewBox="0 0 24 24" role="img" aria-label="现役队员">
        <title>现役队员</title>
        <path fill="currentColor" d="M12 1 22 5v6c0 5.7-4.4 9.8-10 12C6.4 20.8 2 16.7 2 11V5Z" />
        <path fill="var(--accent-strong)" d="M12 1v22c5.6-2.2 10-6.3 10-12V5Z" />
        <path fill="var(--paper)" d="M12 4.5c1.1 4.4 2 5.3 6.5 6.5-4.5 1.2-5.4 2.1-6.5 7-1.1-4.9-2-5.8-6.5-7C10 9.8 10.9 8.9 12 4.5Z" />
      </svg>
      {showTeamLabel && <span className="user-team-label">现役队员</span>}
    </span>
  );
}
