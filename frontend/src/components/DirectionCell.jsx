import { directionParts } from "../utils/formatters";

export function DirectionCell({ message }) {
  const parts = directionParts(message);
  return (
    <div className="direction-cell" title={parts.title}>
      <span className="direction-primary">{parts.primary}</span>
      {parts.secondary && (
        <span className="direction-secondary">{parts.secondary}</span>
      )}
    </div>
  );
}
