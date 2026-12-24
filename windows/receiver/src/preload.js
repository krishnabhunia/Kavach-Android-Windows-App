'use strict';

// The only bridge between the sandboxed page and the main process.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('kavach', {
  // 'darwin' on the Mac: the page words a few lines for macOS (menu bar, not tray).
  platform: process.platform,
  onOpenSettings: (cb) => ipcRenderer.on('ui:openSettings', (_e, group) => cb(String(group || ''))),
  getConfig: () => ipcRenderer.invoke('config:get'),
  copyText: (text) => ipcRenderer.invoke('clip:write', String(text)),
  copyTable: (table) => ipcRenderer.invoke('clip:writeTable', { text: String(table.text), html: String(table.html) }),
  version: () => ipcRenderer.invoke('app:version'),
  checkUpdate: () => ipcRenderer.invoke('update:check'),
  updateState: () => ipcRenderer.invoke('update:state'),
  onUpdateChanged: (cb) => ipcRenderer.on('update:changed', () => cb()),
  applyUpdate: () => ipcRenderer.invoke('update:apply'),
  onUpdateStatus: (cb) => ipcRenderer.on('update:status', (_e, text) => cb(String(text))),
  listVersions: () => ipcRenderer.invoke('update:versions'),
  applyVersion: (tag) => ipcRenderer.invoke('update:applyVersion', String(tag)),
  getSettings: () => ipcRenderer.invoke('settings:get'),
  setSettings: (patch) => ipcRenderer.invoke('settings:set', patch),
  about: () => ipcRenderer.invoke('app:about'),
  openExternal: (url) => ipcRenderer.invoke('app:openExternal', String(url)),
  showWindow: () => ipcRenderer.invoke('app:show')
});
