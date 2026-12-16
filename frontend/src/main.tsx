import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@/styles/index.css';
import { App } from '@/app/App';
import { applyTheme, watchSystemTheme } from '@/lib/theme';

applyTheme();
watchSystemTheme();

async function start() {
  // Mock mode: MSW answers every /api call in the browser, so the app runs with no backend.
  if (import.meta.env.VITE_API_MOCK === 'true') {
    const { startMockWorker } = await import('@/mocks/browser');
    await startMockWorker();
  }
  const root = document.getElementById('root');
  if (!root) throw new Error('#root missing');
  createRoot(root).render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
}

void start();
