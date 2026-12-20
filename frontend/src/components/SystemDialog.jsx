import { Fragment, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { DatePicker } from "./DatePicker";
import { FilterCombobox } from "./FilterCombobox";

/**
 * 将字段列表按相邻的 `section` 名聚合成语义分组卡片。
 *
 * @param {Array<object>} fields 字段定义列表。
 * @returns {Array<{ title: string, fields: Array<{ field: object, index: number }> }>} 分组结果。
 */
function groupFieldsBySection(fields) {
  const sections = [];
  fields.forEach((field, index) => {
    const title = field.section ?? "";
    const last = sections[sections.length - 1];
    if (!last || last.title !== title) {
      sections.push({ title, fields: [{ field, index }] });
    } else {
      last.fields.push({ field, index });
    }
  });
  return sections;
}

/**
 * 系统统一确认/表单对话框，替代浏览器原生 confirm 和 prompt。
 *
 * <p>`dialog` 为空时不渲染；打开时自动聚焦第一个输入框，`Esc` 取消，
 * 回车提交。危险操作使用红色确认按钮。宽表单弹窗统一采用方案 1
 * 语义分组卡片布局，与业务发起/公共控制弹窗保持一致。
 */
export function SystemDialog({ dialog, onCancel, onConfirm }) {
  const [values, setValues] = useState({});
  const firstInputRef = useRef(null);
  const confirmRef = useRef(null);

  useEffect(() => {
    if (!dialog) return;
    const next = {};
    for (const field of dialog.fields ?? []) {
      next[field.name] = field.defaultValue ?? "";
    }
    setValues(next);
  }, [dialog]);

  useEffect(() => {
    if (!dialog) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        // 若弹窗内有已展开的下拉框或日期弹层，优先让内层浮层消费 Esc，不连带关闭整个弹窗。
        if (
          document.querySelector(
            '[data-popup-layer="true"], .dp-popover, [role="listbox"]',
          )
        ) {
          return;
        }
        event.preventDefault();
        event.stopPropagation();
        onCancel();
      }
    };
    // 捕获阶段监听：弹窗优先于底层抽屉拦截 Esc，避免底层抽屉同步关闭。
    document.addEventListener("keydown", handleKeyDown, true);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown, true);
      document.body.style.overflow = previousOverflow;
    };
  }, [dialog, onCancel]);

  useEffect(() => {
    if (!dialog) return;
    if (firstInputRef.current) {
      firstInputRef.current.focus();
      firstInputRef.current.select?.();
      return;
    }
    const firstField = (dialog.fields ?? [])[0];
    if (firstField) {
      const firstControl = document.getElementById(
        `system-dialog-${firstField.name}`,
      );
      if (firstControl && !firstControl.disabled) {
        firstControl.focus();
        return;
      }
    }
    if (confirmRef.current) {
      confirmRef.current.focus();
    }
  }, [dialog]);

  if (!dialog) return null;

  const isDanger = Boolean(dialog.danger || dialog.tone === "danger");
  const fields = dialog.fields ?? [];
  const isoDateTimeRe = /^\d{4}-\d{2}-\d{2}T([01]\d|2[0-3]):[0-5]\d(:[0-5]\d)?$/;
  const isFieldDisabled = (field) =>
    typeof field.disabled === "function"
      ? Boolean(field.disabled(values))
      : Boolean(field.disabled);
  const isFieldRequired = (field) => {
    if (isFieldDisabled(field)) return false;
    if (typeof field.required === "function") {
      return Boolean(field.required(values));
    }
    return field.required !== false;
  };
  const resolveFieldOptions = (field) =>
    typeof field.options === "function" ? field.options(values) : field.options;
  const missingRequired = fields.some(
    (field) =>
      isFieldRequired(field) && !String(values[field.name] ?? "").trim(),
  );
  const invalidDateTimeField = fields.find((field) => {
    if (field.type !== "datetime-local" || isFieldDisabled(field)) return false;
    const raw = String(values[field.name] ?? "").trim();
    if (!raw) return false;
    return !isoDateTimeRe.test(raw);
  });
  const customValidationError =
    !missingRequired && !invalidDateTimeField && typeof dialog.validate === "function"
      ? dialog.validate(values) || ""
      : "";
  const submitBlocked =
    missingRequired || Boolean(invalidDateTimeField) || Boolean(customValidationError);
  const submitBlockedMessage = missingRequired
    ? "请先补全带 * 的必填项"
    : invalidDateTimeField
      ? `「${invalidDateTimeField.label}」须为有效日期与 24 小时制时间（HH:mm）`
      : customValidationError || null;
  const applyChange = (field, value) => {
    setValues((current) => {
      const next = { ...current, [field.name]: value };
      if (field.onChange) {
        Object.assign(next, field.onChange(value, current) ?? {});
      }
      return next;
    });
  };

  const renderField = (field, index) => {
    const spanClass = field.fullWidth ? " is-span-full" : "";
    const disabled = isFieldDisabled(field);
    const required = isFieldRequired(field);
    const fieldOptions = resolveFieldOptions(field);
    if (fieldOptions) {
      return (
        <FilterCombobox
          key={field.name}
          id={`system-dialog-${field.name}`}
          label={`${field.label}${required ? " *" : ""}`}
          variant="dialog"
          fieldClassName={`dialog-field filter-combobox-field${spanClass}`}
          includeEmpty={false}
          disabled={disabled}
          value={values[field.name] ?? ""}
          onChange={(value) => applyChange(field, value)}
          options={fieldOptions.map((option) => ({
            value: option.value,
            primary: option.label ?? option.value,
            secondary:
              option.label && option.label !== option.value
                ? option.value
                : undefined,
          }))}
          hint={field.hint ?? null}
        />
      );
    }
    if (field.type === "date") {
      return (
        <div className={`dialog-field${spanClass}`} key={field.name}>
          <span>
            {field.label}
            {required ? " *" : ""}
          </span>
          <DatePicker
            id={`system-dialog-${field.name}`}
            value={values[field.name] ?? ""}
            required={required}
            disabled={disabled}
            clearable={!required}
            ariaLabel={field.label}
            onChange={(value) => applyChange(field, value)}
          />
          {field.hint && (
            <small className="dialog-field-hint">{field.hint}</small>
          )}
        </div>
      );
    }
    if (field.type === "datetime-local") {
      const raw = String(values[field.name] ?? "").trim();
      const [datePart = "", timePart = ""] = raw.includes("T")
        ? raw.split("T")
        : [raw.slice(0, 10), raw.slice(11, 16)];
      const safeTime = timePart.slice(0, 5);
      const updateDateTime = (nextDate, nextTime, { fallbackZero = false } = {}) => {
        const d = String(nextDate ?? "").trim();
        const t = String(nextTime ?? "").trim();
        if (!d && !t) {
          applyChange(field, "");
          return;
        }
        const resolvedTime = t || (fallbackZero ? "00:00" : "");
        applyChange(field, d ? `${d}T${resolvedTime}` : resolvedTime);
      };
      return (
        <div className={`dialog-field${spanClass}`} key={field.name}>
          <span>
            {field.label}
            {required ? " *" : ""}
          </span>
          <div className="dialog-datetime-row">
            <DatePicker
              id={`system-dialog-${field.name}`}
              value={datePart}
              required={required}
              disabled={disabled}
              clearable={!required}
              ariaLabel={`${field.label}日期`}
              onChange={(nextDate) =>
                updateDateTime(nextDate, safeTime, { fallbackZero: true })
              }
            />
            <input
              type="text"
              className="mono dialog-time-input"
              aria-label={`${field.label}时间（HH:mm）`}
              placeholder="HH:mm"
              maxLength={5}
              inputMode="numeric"
              disabled={disabled}
              value={safeTime}
              onChange={(event) => {
                const cleaned = event.target.value
                  .replace(/[^\d:]/g, "")
                  .slice(0, 5);
                updateDateTime(datePart, cleaned);
              }}
              onBlur={(event) => {
                const match = /^(\d{1,2}):?(\d{2})$/.exec(
                  event.target.value.trim(),
                );
                if (match) {
                  const hh = Math.min(23, Number(match[1]));
                  const mm = Math.min(59, Number(match[2]));
                  const formatted = `${String(hh).padStart(2, "0")}:${String(mm).padStart(2, "0")}`;
                  updateDateTime(datePart, formatted);
                }
              }}
            />
          </div>
          {field.hint && (
            <small className="dialog-field-hint">{field.hint}</small>
          )}
        </div>
      );
    }
    return (
      <label className={`dialog-field${spanClass}`} key={field.name}>
        <span>
          {field.label}
          {required ? " *" : ""}
        </span>
        <input
          ref={index === 0 ? firstInputRef : undefined}
          type={field.type ?? "text"}
          disabled={disabled}
          value={values[field.name] ?? ""}
          placeholder={field.placeholder ?? ""}
          autoComplete="off"
          onChange={(event) => applyChange(field, event.target.value)}
        />
        {field.hint && (
          <small className="dialog-field-hint">{field.hint}</small>
        )}
      </label>
    );
  };

  const useSectionCardLayout = Boolean(dialog.wide && fields.length > 0);
  const sections = useSectionCardLayout ? groupFieldsBySection(fields) : [];

  return createPortal(
    <div
      className="dialog-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onCancel();
      }}
    >
      {useSectionCardLayout ? (
        <div
          className="dialog-card form-dialog-card is-wide"
          role="dialog"
          aria-modal="true"
          aria-labelledby="system-dialog-title"
        >
          <div className="form-dialog-header">
            <div className="form-dialog-header-main">
              {dialog.eyebrow && (
                <span className="form-dialog-eyebrow">{dialog.eyebrow}</span>
              )}
              <h2 id="system-dialog-title">{dialog.title}</h2>
              {dialog.message && <p>{dialog.message}</p>}
            </div>
            <button
              type="button"
              className="ghost form-dialog-close"
              onClick={onCancel}
            >
              关闭
            </button>
          </div>

          <form
            className="form-dialog-form"
            onSubmit={(event) => {
              event.preventDefault();
              if (!submitBlocked) onConfirm(values);
            }}
          >
            <div className="form-dialog-body">
              {dialog.note && (
                <div className="form-info-banner">
                  <span>{dialog.note}</span>
                </div>
              )}

              {sections.map((section, sectionIndex) => {
                const count = section.fields.length;
                const hasFullWidth = section.fields.some(
                  ({ field }) => field.fullWidth,
                );
                const hasDateTime = section.fields.some(
                  ({ field }) => field.type === "datetime-local",
                );
                const colsClass =
                  count === 1
                    ? "cols-1"
                    : count === 3 && !hasFullWidth && !hasDateTime
                      ? "cols-3"
                      : "cols-2";
                return (
                  <section
                    key={section.title || `section-${sectionIndex}`}
                    className={`form-section ${sectionIndex % 2 === 1 ? "is-white" : ""}`.trim()}
                  >
                    {section.title && (
                      <div className="form-section-head">
                        <div className="form-section-heading">
                          <span
                            className={`form-section-num ${sectionIndex === 0 ? "is-primary" : ""}`.trim()}
                          >
                            {sectionIndex + 1}
                          </span>
                          <span className="form-section-title">
                            {section.title}
                          </span>
                        </div>
                      </div>
                    )}
                    <div className={`form-section-grid ${colsClass}`}>
                      {section.fields.map(({ field, index }) =>
                        renderField(field, index),
                      )}
                    </div>
                  </section>
                );
              })}
            </div>

            <div className="form-dialog-footer">
              <span
                className={`form-dialog-footer-hint ${submitBlocked ? "is-warn" : ""}`.trim()}
              >
                {submitBlockedMessage ??
                  dialog.footerHint ??
                  "确认关键要素无误后即可提交"}
              </span>
              <div className="dialog-actions">
                <button type="button" className="ghost" onClick={onCancel}>
                  {dialog.cancelLabel ?? "取消"}
                </button>
                <button
                  ref={confirmRef}
                  type="submit"
                  className={`dialog-confirm ${isDanger ? "is-danger" : ""}`.trim()}
                  disabled={submitBlocked}
                >
                  {dialog.confirmLabel ?? "确定"}
                </button>
              </div>
            </div>
          </form>
        </div>
      ) : (
        <form
          className={`dialog-card ${dialog.wide ? "is-wide" : ""}`.trim()}
          role="dialog"
          aria-modal="true"
          aria-labelledby="system-dialog-title"
          onSubmit={(event) => {
            event.preventDefault();
            if (!submitBlocked) onConfirm(values);
          }}
        >
          <h2 id="system-dialog-title">{dialog.title}</h2>
          {dialog.message && <p className="dialog-message">{dialog.message}</p>}
          {dialog.note && <p className="dialog-note">{dialog.note}</p>}
          <div className="dialog-fields">
            {fields.map((field, index) => {
              const showSection =
                field.section && fields[index - 1]?.section !== field.section;
              return (
                <Fragment key={field.name}>
                  {showSection && (
                    <div className="dialog-section-title">{field.section}</div>
                  )}
                  {renderField(field, index)}
                </Fragment>
              );
            })}
          </div>
          {submitBlockedMessage && (
            <p className="form-dialog-footer-hint is-warn" role="alert">
              {submitBlockedMessage}
            </p>
          )}
          <div className="dialog-actions">
            <button type="button" className="ghost" onClick={onCancel}>
              {dialog.cancelLabel ?? "取消"}
            </button>
            <button
              ref={confirmRef}
              type="submit"
              className={`dialog-confirm ${isDanger ? "is-danger" : ""}`.trim()}
              disabled={submitBlocked}
            >
              {dialog.confirmLabel ?? "确定"}
            </button>
          </div>
        </form>
      )}
    </div>,
    document.body,
  );
}
