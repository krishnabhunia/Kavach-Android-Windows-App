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
  onUpdateStatus: (cb) => ipcRenderer.on('update:status', (_e, text) => cb(String(text)))
});
