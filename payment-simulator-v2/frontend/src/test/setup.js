import { afterEach, vi } from 'vitest';
import { cleanup } from '@testing-library/react';

Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: vi.fn(() => ({ matches: false, addEventListener() {}, removeEventListener() {} })) });
HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
HTMLDialogElement.prototype.close = function () { this.removeAttribute('open'); };
class TestSocket {
  constructor() { this.readyState = 0; }
  close() { this.readyState = 3; }
}
vi.stubGlobal('WebSocket', TestSocket);
afterEach(() => { cleanup(); localStorage.clear(); vi.restoreAllMocks(); });
