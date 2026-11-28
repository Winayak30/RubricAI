import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, ApiError, setAuthToken, setOnUnauthorized } from '../api/client';
import type { AuthMeResponse, UserRole } from '../api/types';

const TOKEN_STORAGE_KEY = 'rubricai.accessToken';

interface AuthContextValue {
  user: AuthMeResponse | null;
  token: string | null;
  isLoading: boolean;
  login: (email: string, password: string) => Promise<AuthMeResponse>;
  register: (email: string, password: string, role: UserRole) => Promise<void>;
  logout: () => void;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

function readStoredToken(): string | null {
  try {
    return window.sessionStorage.getItem(TOKEN_STORAGE_KEY);
  } catch {
    return null;
  }
}

function writeStoredToken(token: string | null): void {
  try {
    if (token) {
      window.sessionStorage.setItem(TOKEN_STORAGE_KEY, token);
    } else {
      window.sessionStorage.removeItem(TOKEN_STORAGE_KEY);
    }
  } catch {
    // sessionStorage unavailable; memory-only still works
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const [token, setTokenState] = useState<string | null>(() => {
    const initial = readStoredToken();
    setAuthToken(initial);
    return initial;
  });
  const [user, setUser] = useState<AuthMeResponse | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(() => Boolean(readStoredToken()));

  const clearSession = useCallback(() => {
    setAuthToken(null);
    writeStoredToken(null);
    setTokenState(null);
    setUser(null);
    queryClient.clear();
  }, [queryClient]);

  useEffect(() => {
    setOnUnauthorized(() => {
      clearSession();
    });
    return () => setOnUnauthorized(null);
  }, [clearSession]);

  useEffect(() => {
    let active = true;
    async function hydrate() {
      if (!token) {
        setUser(null);
        setIsLoading(false);
        return;
      }
      setAuthToken(token);
      setIsLoading(true);
      try {
        const me = await api.auth.me();
        if (active) {
          setUser(me);
        }
      } catch (err) {
        if (active) {
          if (err instanceof ApiError && (err.status === 401 || err.status === 403)) {
            clearSession();
          } else {
            clearSession();
          }
        }
      } finally {
        if (active) {
          setIsLoading(false);
        }
      }
    }
    hydrate();
    return () => {
      active = false;
    };
  }, [token, clearSession]);

  const login = useCallback(
    async (email: string, password: string): Promise<AuthMeResponse> => {
      const res = await api.auth.login({ email, password });
      setAuthToken(res.accessToken);
      writeStoredToken(res.accessToken);
      setTokenState(res.accessToken);
      const me = await api.auth.me();
      setUser(me);
      queryClient.clear();
      return me;
    },
    [queryClient],
  );

  const register = useCallback(async (email: string, password: string, role: UserRole) => {
    await api.auth.register({ email, password, role });
  }, []);

  const logout = useCallback(() => {
    clearSession();
  }, [clearSession]);

  const value = useMemo<AuthContextValue>(
    () => ({ user, token, isLoading, login, register, logout }),
    [user, token, isLoading, login, register, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider');
  }
  return ctx;
}
