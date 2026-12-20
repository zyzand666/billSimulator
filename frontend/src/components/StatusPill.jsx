export function StatusPill({ value, labels = {} }) {
  const label = labels?.[value] ?? value ?? "-";
  return (
    <span className={`pill status-${String(value).toLowerCase()}`}>
      {label}
    </span>
  );
}
