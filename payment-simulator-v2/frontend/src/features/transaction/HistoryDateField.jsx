import React, { useId, useLayoutEffect, useRef } from 'react';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';

export function parseCalendarDate(value) {
  const match = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(value || '');
  if (!match || Number(match[3]) < 1) return null;
  const iso = `${match[3]}-${match[2]}-${match[1]}`;
  const date = new Date(iso + 'T00:00:00Z');
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === iso ? iso : null;
}
export function formatCalendarDate(value) {
  return value ? value.split('-').reverse().join('/') : '';
}
export function HistoryDateField({ label, value, onChange, error }) {
  const { t } = useI18n();
  const id = useId();
  const picker = useRef(null);
  const input = useRef(null);
  const caret = useRef(null);
  useLayoutEffect(() => {
    if (caret.current !== null) {
      input.current?.setSelectionRange(caret.current, caret.current);
      caret.current = null;
    }
  });
  function changeDate(event) {
    const text = event.target.value;
    const position = event.target.selectionStart ?? text.length;
    let digits = text.replace(/\D/g, '').slice(0, 8);
    let count = text.slice(0, position).replace(/\D/g, '').length;
    // Deleting a separator also removes the preceding digit, so Backspace keeps working.
    if (text.length < value.length && digits === value.replace(/\D/g, '') && value[position] === '/') {
      digits = digits.slice(0, count - 1) + digits.slice(count);
      count--;
    }
    const formatted = [digits.slice(0, 2), digits.slice(2, 4), digits.slice(4, 8)].filter(Boolean).join('/');
    caret.current = Math.min(formatted.length, count + (count > 2 ? 1 : 0) + (count > 4 ? 1 : 0));
    onChange({ target: { value: formatted } });
  }
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <div className="history-date-field">
        <input
          id={id}
          ref={input}
          type="text"
          inputMode="numeric"
          placeholder="dd/mm/yyyy"
          autoComplete="off"
          maxLength={10}
          value={value}
          onChange={changeDate}
          aria-invalid={!!error}
          aria-describedby={error ? id + '-error' : undefined}
        />
        <button
          type="button"
          className="calendar-trigger"
          aria-label={t('chooseDate') + ': ' + label}
          onClick={() => {
            if (picker.current?.showPicker) picker.current.showPicker();
            else picker.current?.click();
          }}
        >
          <svg
            aria-hidden="true"
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.65"
          >
            <rect x="3" y="5" width="18" height="16" rx="2" />
            <path d="M7 2v6m10-6v6M3 11h18" />
          </svg>
        </button>
        <input
          className="native-date"
          ref={picker}
          type="date"
          tabIndex={-1}
          aria-hidden="true"
          value={parseCalendarDate(value) || ''}
          onChange={(event) => onChange({ target: { value: formatCalendarDate(event.target.value) } })}
        />
      </div>
      {error && (
        <p id={id + '-error'} className="field-error">
          {t(error)}
        </p>
      )}
    </div>
  );
}
