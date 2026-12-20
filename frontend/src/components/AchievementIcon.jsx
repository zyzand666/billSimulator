// 统一的线性+轻填充双色 SVG 徽章图标，替代系统原生 Emoji，适配金融控制台视觉质感。

function Svg({ children, size = 20, className = "" }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      aria-hidden="true"
    >
      {children}
    </svg>
  );
}

export function AchievementIcon({ iconKey, size = 20, className = "" }) {
  switch (iconKey) {
    case "trophy":
      return (
        <Svg size={size} className={className}>
          <path d="M7 4h10v5a5 5 0 0 1-10 0V4z" fill="currentColor" fillOpacity="0.14" />
          <path d="M7 6H4a1 1 0 0 0-1 1v1a3 3 0 0 0 3 3h1" />
          <path d="M17 6h3a1 1 0 0 1 1 1v1a3 3 0 0 1-3 3h-1" />
          <path d="M12 14v4" />
          <path d="M8 21h8" />
          <path d="M9 18h6" />
        </Svg>
      );
    case "mystery":
      return (
        <Svg size={size} className={className}>
          <circle cx="12" cy="12" r="9" fill="currentColor" fillOpacity="0.08" />
          <path d="M9.4 9.3a2.8 2.8 0 0 1 5.3.9c0 1.8-2.7 2.2-2.7 3.8" />
          <circle cx="12" cy="17.2" r="0.7" fill="currentColor" stroke="none" />
        </Svg>
      );
    case "ticket":
      return (
        <Svg size={size} className={className}>
          <path
            d="M3 8a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v2a2 2 0 0 0 0 4v2a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-2a2 2 0 0 0 0-4V8z"
            fill="currentColor"
            fillOpacity="0.12"
          />
          <path d="M9 9v6" strokeDasharray="2 2" />
          <path d="M13 10h4M13 14h3" />
        </Svg>
      );
    case "receipt":
      return (
        <Svg size={size} className={className}>
          <path
            d="M5 3h14v18l-2.5-1.5L14 21l-2-1.5L10 21l-2.5-1.5L5 21V3z"
            fill="currentColor"
            fillOpacity="0.12"
          />
          <path d="M8.5 8h7M8.5 11.5h7M8.5 15h4.5" />
        </Svg>
      );
    case "rocket":
      return (
        <Svg size={size} className={className}>
          <path
            d="M14.5 4.5c2.6-.5 4.7-.5 5 0 .5.3.5 2.4 0 5-.8 3.6-3.7 6.7-7.4 8.3l-4-4c1.6-3.7 4.7-6.6 8.4-7.3z"
            fill="currentColor"
            fillOpacity="0.14"
          />
          <path d="M8.1 13.8 5 14l-1 4 4-1 .2-3.1" />
          <circle cx="14.5" cy="9.5" r="1.4" />
        </Svg>
      );
    case "split":
      return (
        <Svg size={size} className={className}>
          <circle cx="6.5" cy="7" r="2.5" fill="currentColor" fillOpacity="0.14" />
          <circle cx="6.5" cy="17" r="2.5" fill="currentColor" fillOpacity="0.14" />
          <path d="M8.6 8.4 19 16" />
          <path d="M8.6 15.6 19 8" />
        </Svg>
      );
    case "compass":
      return (
        <Svg size={size} className={className}>
          <circle cx="12" cy="12" r="9" fill="currentColor" fillOpacity="0.1" />
          <polygon
            points="15.8 8.2 13.7 13.7 8.2 15.8 10.3 10.3 15.8 8.2"
            fill="currentColor"
            fillOpacity="0.22"
          />
        </Svg>
      );
    case "lifecycle":
      return (
        <Svg size={size} className={className}>
          <path d="M20 12a8 8 0 1 1-2.3-5.6" />
          <path d="M20 4v5h-5" />
          <path d="m9 12.2 2 2 4.2-4.4" />
        </Svg>
      );
    case "gate":
      return (
        <Svg size={size} className={className}>
          <path
            d="M12 3 5 6v6c0 4.6 3 7.8 7 9 4-1.2 7-4.4 7-9V6l-7-3z"
            fill="currentColor"
            fillOpacity="0.14"
          />
          <path d="m9 12 2 2 4-4" />
        </Svg>
      );
    case "keyRotate":
      return (
        <Svg size={size} className={className}>
          <circle cx="8.5" cy="12" r="3.2" fill="currentColor" fillOpacity="0.14" />
          <path d="M11.7 12H20" />
          <path d="M17 12v2.5M19.5 12v2" />
          <path d="M5.5 6.3A7.5 7.5 0 0 1 17.7 6" />
          <path d="M18 3.5V6h-2.5" />
        </Svg>
      );
    case "antenna":
      return (
        <Svg size={size} className={className}>
          <circle cx="12" cy="10" r="2" fill="currentColor" fillOpacity="0.25" />
          <path d="M12 12v8M9 20h6" />
          <path d="M8.5 6.5a5 5 0 0 0 0 7" />
          <path d="M15.5 6.5a5 5 0 0 1 0 7" />
          <path d="M5.6 4a9 9 0 0 0 0 12" />
          <path d="M18.4 4a9 9 0 0 1 0 12" />
        </Svg>
      );
    case "broadcast":
      return (
        <Svg size={size} className={className}>
          <rect x="4" y="4" width="6" height="6" rx="1.5" fill="currentColor" fillOpacity="0.14" />
          <rect x="14" y="4" width="6" height="6" rx="1.5" fill="currentColor" fillOpacity="0.14" />
          <rect x="4" y="14" width="6" height="6" rx="1.5" fill="currentColor" fillOpacity="0.14" />
          <rect x="14" y="14" width="6" height="6" rx="1.5" fill="currentColor" fillOpacity="0.26" />
          <path d="M10 7h4M7 10v4M17 10v4M10 17h4" />
        </Svg>
      );
    case "merge":
      return (
        <Svg size={size} className={className}>
          <circle cx="6.5" cy="6.5" r="2.5" fill="currentColor" fillOpacity="0.14" />
          <circle cx="6.5" cy="17.5" r="2.5" fill="currentColor" fillOpacity="0.14" />
          <circle cx="17.5" cy="12" r="2.5" fill="currentColor" fillOpacity="0.24" />
          <path d="M9 6.5c3 0 3 5.5 6 5.5" />
          <path d="M9 17.5c3 0 3-5.5 6-5.5" />
        </Svg>
      );
    case "clipboardCheck":
      return (
        <Svg size={size} className={className}>
          <rect x="5" y="5" width="14" height="16" rx="2" fill="currentColor" fillOpacity="0.12" />
          <path d="M9 3h6v3H9z" fill="currentColor" fillOpacity="0.2" />
          <path d="m9 13 2 2 4-4" />
        </Svg>
      );
    case "lockShield":
      return (
        <Svg size={size} className={className}>
          <rect x="5" y="11" width="14" height="9" rx="2" fill="currentColor" fillOpacity="0.14" />
          <path d="M8 11V8a4 4 0 0 1 8 0v3" />
          <circle cx="12" cy="15.5" r="1.2" fill="currentColor" stroke="none" />
        </Svg>
      );
    case "gavel":
      return (
        <Svg size={size} className={className}>
          <path d="m14 5 5 5-3 3-5-5 3-3z" fill="currentColor" fillOpacity="0.18" />
          <path d="m12.5 9.5-7 7" />
          <path d="M4 20h9" />
          <path d="m11 6 1.5-1.5M17.5 11.5 19 10" />
        </Svg>
      );
    case "bugShield":
      return (
        <Svg size={size} className={className}>
          <path
            d="M12 3 5 6v6c0 4.6 3 7.8 7 9 4-1.2 7-4.4 7-9V6l-7-3z"
            fill="currentColor"
            fillOpacity="0.12"
          />
          <path d="M12 8v5" />
          <circle cx="12" cy="15.8" r="0.8" fill="currentColor" stroke="none" />
        </Svg>
      );
    case "moon":
      return (
        <Svg size={size} className={className}>
          <path
            d="M19.5 14.5A7.5 7.5 0 0 1 9.5 4.5a7.5 7.5 0 1 0 10 10z"
            fill="currentColor"
            fillOpacity="0.16"
          />
        </Svg>
      );
    case "scale":
      return (
        <Svg size={size} className={className}>
          <path d="M12 4v16M7 20h10M5 8h14" />
          <path d="m5 8-2.5 5h5L5 8z" fill="currentColor" fillOpacity="0.16" />
          <path d="m19 8-2.5 5h5L19 8z" fill="currentColor" fillOpacity="0.16" />
        </Svg>
      );
    case "mail":
      return (
        <Svg size={size} className={className}>
          <rect x="3" y="5" width="18" height="14" rx="2" fill="currentColor" fillOpacity="0.12" />
          <path d="m4 7 8 6 8-6" />
        </Svg>
      );
    case "crown":
      return (
        <Svg size={size} className={className}>
          <path
            d="m3 17 2-9 5 4 2-6 2 6 5-4 2 9H3z"
            fill="currentColor"
            fillOpacity="0.22"
          />
          <path d="M4 20h16" />
        </Svg>
      );
    case "hourglass":
      return (
        <Svg size={size} className={className}>
          <path d="M6 3h12M6 21h12" />
          <path
            d="M7 3v4l5 5 5-5V3M7 21v-4l5-5 5 5v4"
            fill="currentColor"
            fillOpacity="0.12"
          />
        </Svg>
      );
    case "fileSearch":
      return (
        <Svg size={size} className={className}>
          <path d="M6 3h8l4 4v14H6V3z" fill="currentColor" fillOpacity="0.1" />
          <circle cx="11.5" cy="13.5" r="2.8" fill="currentColor" fillOpacity="0.16" />
          <path d="m13.7 15.7 2 2" />
        </Svg>
      );
    case "searchBolt":
      return (
        <Svg size={size} className={className}>
          <circle cx="10.5" cy="10.5" r="6.5" fill="currentColor" fillOpacity="0.12" />
          <path d="m15.5 15.5 4.5 4.5" />
          <path d="m11 7.5-2.2 3.2h2.2l-.7 2.8 2.4-3.4h-2.2l.5-2.6z" />
        </Svg>
      );
    case "bookFlow":
      return (
        <Svg size={size} className={className}>
          <path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H12v17H6.5A2.5 2.5 0 0 0 4 22V5.5z" fill="currentColor" fillOpacity="0.12" />
          <path d="M20 5.5A2.5 2.5 0 0 0 17.5 3H12v17h5.5A2.5 2.5 0 0 1 20 22V5.5z" fill="currentColor" fillOpacity="0.12" />
          <path d="M7 8h2.5M7 11.5h2.5M14.5 8H17M14.5 11.5H17" />
        </Svg>
      );
    case "nightCity":
      return (
        <Svg size={size} className={className}>
          <path d="M4 20V10h5v10M9 20V6h6v14M15 20v-8h5v8" fill="currentColor" fillOpacity="0.14" />
          <path d="M18.5 4.5a2.5 2.5 0 0 0 2.5 2.5 2.5 2.5 0 1 1-2.5-2.5z" />
        </Svg>
      );
    case "sunrise":
      return (
        <Svg size={size} className={className}>
          <path d="M12 4v3M5.6 8.6l2.1 2.1M18.4 8.6l-2.1 2.1" />
          <path d="M7 16a5 5 0 0 1 10 0" fill="currentColor" fillOpacity="0.18" />
          <path d="M3 16h18M6 20h12" />
        </Svg>
      );
    case "calendarArrow":
      return (
        <Svg size={size} className={className}>
          <rect x="4" y="5" width="16" height="15" rx="2" fill="currentColor" fillOpacity="0.12" />
          <path d="M8 3v4M16 3v4M4 10h16" />
          <path d="M9 15h6m-2.5-2.5L15 15l-2.5 2.5" />
        </Svg>
      );
    default:
      return (
        <Svg size={size} className={className}>
          <circle cx="12" cy="12" r="8" fill="currentColor" fillOpacity="0.12" />
          <path d="m9 12 2 2 4-4" />
        </Svg>
      );
  }
}
