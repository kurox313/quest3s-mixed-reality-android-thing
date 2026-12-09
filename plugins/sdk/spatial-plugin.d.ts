// Type declarations for the Spatial plugin SDK (protocol v1).
// Optional: copy next to your plugin and add `/// <reference path="spatial-plugin.d.ts" />`
// for editor autocomplete. SPDX-License-Identifier: GPL-3.0-or-later

export {};

declare global {
  interface Window { spatial: Spatial.Api }
  const spatial: Spatial.Api;

  namespace Spatial {
    type Json = null | boolean | number | string | Json[] | { [key: string]: Json };

    interface ThemeTokens {
      background?: string; surface?: string; surfaceStrong?: string;
      text?: string; textMuted?: string; accent?: string; accentText?: string;
      danger?: string; radius?: string; font?: string;
      [token: string]: string | undefined;
    }
    interface Theme { id: string; mode: 'dark' | 'light'; tokens: ThemeTokens }

    interface HelloInfo {
      protocol: number;
      host: { name: string; version: string; platform: string };
      plugin: { id: string; name: string; version: string };
      /** Which part of the manifest this page was opened for. */
      contribution: { kind: 'widget' | 'panel' | 'background'; id: string };
      /** Stable per placed widget/panel; use it to keep separate data per instance. */
      instanceId: string;
      /** Whatever another page passed to spatial.panels.open(..., { data }). */
      launchData: Json;
      theme: Theme;
      permissions: { granted: string[]; optional: string[] };
      locale: string;
    }

    interface ViewInfo { viewId: string; instanceId: string; width: number; height: number; visible: boolean }
    interface MediaState { available: boolean; playing: boolean; title?: string; artist?: string; app?: string; positionMs?: number; durationMs?: number }
    interface AppInfo { packageName: string; label: string }

    interface EventMap {
      theme: Theme;
      visibility: { visible: boolean };
      command: { id: string; args: Json };
      alarm: { id: string };
      media: MediaState;
      storage: { key: string | null };
      permissions: { granted: string[] };
    }

    interface SpatialError extends Error { code: string }

    interface Api {
      readonly protocol: 1;
      ready(): Promise<HelloInfo>;
      on<K extends keyof EventMap>(name: K, fn: (data: EventMap[K]) => void): () => void;
      off<K extends keyof EventMap>(name: K, fn: (data: EventMap[K]) => void): void;
      call(method: string, params?: Json): Promise<any>;
      storage: {
        get<T = Json>(key: string, fallback?: T): Promise<T>;
        set(key: string, value: Json): Promise<void>;
        remove(key: string): Promise<void>;
        keys(): Promise<string[]>;
        clear(): Promise<void>;
      };
      view: {
        info(): Promise<ViewInfo>;
        setTitle(title: string): Promise<void>;
        /** Size in meters. Clamped to the manifest's minSize/maxSize. */
        resize(size: { width: number; height: number }): Promise<void>;
        close(): Promise<void>;
      };
      panels: { open(panelId: string, options?: { data?: Json }): Promise<{ viewId: string }> };
      permissions: {
        list(): Promise<{ granted: string[]; optional: string[] }>;
        has(permission: string): Promise<boolean>;
        /** Only for permissions listed in the manifest's optionalPermissions. */
        request(permission: string): Promise<boolean>;
      };
      /** Needs the "notifications" permission. */
      notify(options: { title: string; body?: string }): Promise<void>;
      /**
       * Needs "notifications". The launcher shows the notification at the given time
       * even if your page is asleep or closed. Max 20 alarms per plugin; setting an
       * existing id replaces it.
       */
      alarms: {
        set(id: string, at: Date | number, options: { title: string; body?: string }): Promise<void>;
        cancel(id: string): Promise<void>;
        list(): Promise<{ id: string; at: number; title: string; body: string }[]>;
      };
      /** Needs "clipboard.write". */
      clipboard: { writeText(text: string): Promise<void> };
      /** Needs "media.control". */
      media: {
        state(): Promise<MediaState>;
        play(): Promise<void>; pause(): Promise<void>; toggle(): Promise<void>;
        next(): Promise<void>; previous(): Promise<void>;
      };
      /** Needs "apps". */
      apps: { list(): Promise<AppInfo[]>; launch(packageName: string): Promise<void> };
      /** Opens an https link in the headset browser, after the user confirms. */
      openUrl(url: string): Promise<void>;
      SpatialError: (code: string, message?: string) => SpatialError;
    }
  }
}
