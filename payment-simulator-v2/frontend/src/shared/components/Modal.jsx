import React, { useLayoutEffect, useRef, useState } from 'react';
import { useI18n } from '../preferences/UiPreferences.jsx';

import { Icon } from './Icon.jsx';
import { ErrorNotice } from './Form.jsx';
export function Modal({ title, children, onDismiss, panel = false, centered = false, busy = false, footer }) {
  const ref = useRef(null);
  const { t } = useI18n();
  useLayoutEffect(() => {
    const before = document.activeElement;
    const dialog = ref.current;
    dialog.showModal();
    dialog.querySelector('input:not([readonly]):not([disabled]), select, textarea, button')?.focus();
    return () => {
      dialog.close();
      before?.isConnected && before.focus();
    };
  }, []);
  return (
    <dialog
      ref={ref}
      className={panel ? 'modal editor-panel' : centered ? 'modal editor-dialog' : 'modal confirm-dialog'}
      aria-label={title}
      onCancel={(e) => {
        e.preventDefault();
        e.stopPropagation();
        if (!busy) onDismiss();
      }}
      onClick={(e) => {
        if (e.target === e.currentTarget && !busy) onDismiss();
      }}
    >
      <section className="modal-content">
        <header className="modal-heading">
          <h2>{title}</h2>
          <div className="modal-tools">
            <button
              type="button"
              className="icon-button"
              disabled={busy}
              aria-label={t('close')}
              onClick={onDismiss}
            >
              <Icon name="close" />
            </button>
          </div>
        </header>
        <div className="modal-body">{children}</div>
        {footer && <footer className="modal-footer">{footer}</footer>}
      </section>
    </dialog>
  );
}
export function ConfirmDialog({ title, children, onConfirm, onCancel, confirmLabel, danger = false }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const pending = useRef(false);
  async function confirm() {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    try {
      await onConfirm();
    } catch (failure) {
      setError(failure);
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }
  return (
    <Modal
      title={title}
      onDismiss={onCancel}
      busy={busy}
      footer={
        <>
          <button type="button" className="button secondary" onClick={onCancel} disabled={busy}>
            {t('cancel')}
          </button>
          <button
            type="button"
            className={'button ' + (danger ? 'danger' : 'primary')}
            onClick={confirm}
            disabled={busy}
          >
            {busy ? t('confirming') : confirmLabel || t('confirm')}
          </button>
        </>
      }
    >
      <div className="dialog-copy">{children}</div>
      <ErrorNotice error={error} />
    </Modal>
  );
}
export function EditorPanel({ title, children, onClose, dirty = false, busy = false, centered = false }) {
  const { t } = useI18n();
  const [confirm, setConfirm] = useState(false);
  function dismiss() {
    if (busy) return;
    if (dirty) setConfirm(true);
    else onClose();
  }
  return (
    <>
      <Modal panel={!centered} centered={centered} title={title} onDismiss={dismiss} busy={busy}>
        {typeof children === 'function' ? children(dismiss) : children}
      </Modal>
      {confirm && (
        <ConfirmDialog
          title={t('unsavedTitle')}
          onCancel={() => setConfirm(false)}
          onConfirm={() => {
            setConfirm(false);
            onClose();
          }}
          confirmLabel={t('discard')}
          danger
        >
          {t('unsavedBody')}
        </ConfirmDialog>
      )}
    </>
  );
}
