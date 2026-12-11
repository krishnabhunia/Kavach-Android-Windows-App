'use strict';

// The only bridge between the sandboxed page and the main process.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('kavach', {
  getConfig: () => ipcRenderer.invoke('config:get'),
  saveConfig: (text) => ipcRenderer.invoke('config:save', String(text)),
  clearConfig: () => ipcRenderer.invoke('config:clear'),
  version: () => ipcRenderer.invoke('app:version'),
  checkUpdate: () => ipcRenderer.invoke('update:check'),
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
