import React, { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useI18n } from '../../../shared/preferences/UiPreferences.jsx';
import { Icon } from '../../../shared/components/Icon.jsx';
export function ActionMenu({ name, actions }) {
  const { t } = useI18n(); const [position, setPosition] = useState(null); const menu = useRef(null); const button = useRef(null);
  function close() { setPosition(null); button.current?.focus(); }
  function open() { const rect = button.current.getBoundingClientRect(); setPosition({ left: Math.max(8, Math.min(rect.right - 200, innerWidth - 208)), top: Math.max(8, Math.min(rect.bottom + 4, innerHeight - actions.length * 44 - 24)) }); }
  useEffect(() => {
    if (!position) return;
    const outside = e => { if (!menu.current?.contains(e.target) && !button.current?.contains(e.target)) setPosition(null); };
    const dismiss = () => setPosition(null);
    document.addEventListener('pointerdown', outside); window.addEventListener('resize', dismiss); window.addEventListener('scroll', dismiss, true);
    menu.current?.querySelector('[role=menuitem]')?.focus();
    return () => { document.removeEventListener('pointerdown', outside); window.removeEventListener('resize', dismiss); window.removeEventListener('scroll', dismiss, true); };
  }, [position]);
  function keydown(e) {
    if (e.key === 'Escape') { e.preventDefault(); close(); }
    if (['ArrowDown', 'ArrowUp'].includes(e.key)) { e.preventDefault(); const options = [...menu.current.querySelectorAll('[role=menuitem]')]; const index = options.indexOf(document.activeElement); options[(index + (e.key === 'ArrowDown' ? 1 : -1) + options.length) % options.length]?.focus(); }
    if (e.key === 'Tab') setPosition(null);
  }
  return <div className="action-menu"><button type="button" className="icon-button" aria-haspopup="menu" aria-expanded={!!position} aria-label={t('actionFor', { name })} ref={button} onKeyDown={e => { if (e.key === 'ArrowDown') { e.preventDefault(); open(); } }} onClick={() => position ? close() : open()}><Icon name="more" /></button>{position && createPortal(<div ref={menu} className="menu-popover" role="menu" style={{ position: 'fixed', right: 'auto', width: 200, ...position }} onKeyDown={keydown}>{actions.map(action => <button role="menuitem" type="button" key={action.label} className={action.danger ? 'text-danger' : ''} onClick={() => { close(); action.run(); }}>{t(action.label)}</button>)}</div>, document.body)}</div>;
}
