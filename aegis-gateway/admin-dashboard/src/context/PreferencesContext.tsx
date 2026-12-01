import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from 'react';
import {
  translations,
  type Locale,
  type ThemeMode,
  type TranslationDict,
} from '../i18n/translations';

interface PreferencesValue {
  theme: ThemeMode;
  toggleTheme: () => void;
  locale: Locale;
  setLocale: (loc: Locale) => void;
  t: TranslationDict;
}

const PreferencesContext = createContext<PreferencesValue | null>(null);

export function PreferencesProvider({ children }: { children: ReactNode }) {
  const [theme, setTheme] = useState<ThemeMode>(() => {
    const saved = localStorage.getItem('aegis-theme');
    return saved === 'light' || saved === 'dark' ? saved : 'dark';
  });

  const [locale, setLocaleState] = useState<Locale>(() => {
    const saved = localStorage.getItem('aegis-locale');
    return saved === 'en' || saved === 'tr' ? saved : 'tr';
  });

  useEffect(() => {
    localStorage.setItem('aegis-theme', theme);
    const root = document.documentElement;
    if (theme === 'dark') {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }
  }, [theme]);

  useEffect(() => {
    localStorage.setItem('aegis-locale', locale);
    document.documentElement.lang = locale;
  }, [locale]);

  function toggleTheme() {
    setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'));
  }

  function setLocale(loc: Locale) {
    setLocaleState(loc);
  }

  return (
    <PreferencesContext.Provider
      value={{
        theme,
        toggleTheme,
        locale,
        setLocale,
        t: translations[locale],
      }}
    >
      {children}
    </PreferencesContext.Provider>
  );
}

export function usePreferences(): PreferencesValue {
  const ctx = useContext(PreferencesContext);
  if (!ctx) {
    throw new Error('usePreferences must be used inside PreferencesProvider');
  }
  return ctx;
}
