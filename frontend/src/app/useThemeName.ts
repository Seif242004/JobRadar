import { useEffect, useState } from 'react';

type ThemeName = 'light' | 'dark';

function read(): ThemeName {
  return document.documentElement.dataset.theme === 'light' ? 'light' : 'dark';
}

/** The theme on <html data-theme>, kept current when anything flips it. */
export function useThemeName(): ThemeName {
  const [theme, setTheme] = useState<ThemeName>(read);
  useEffect(() => {
    if (typeof MutationObserver === 'undefined') return;
    const observer = new MutationObserver(() => {
      setTheme(read());
    });
    observer.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
    return () => {
      observer.disconnect();
    };
  }, []);
  return theme;
}
