'use strict';
// EasyTrans（安卓）适配：本机没有 ws://127.0.0.1:8089 读通道，让 transport.js 直接走 fetch
window.EASYTRANS = { platform: 'android' };
