// Liquid glass for the launcher.
//
// The library in this folder (dashersw/liquid-glass-js, MIT) turns an element into a pane of
// glass: a canvas whose shader samples what is drawn behind it and refracts the pixels along
// its edges. That is the part a native drawable cannot do, so the launcher hands this page
// the wallpaper and the rectangle of every glass surface, and the page paints them.
//
// window.launcherGlass.ready({ wallpaper, panels: [{x,y,w,h,r}], params }) is called by the
// launcher once the WebView has loaded; window.launcherGlass.controls(params) updates the
// glass parameters without rebuilding the panes.
;(function () {
  'use strict'

  function applyControls(params) {
    window.glassControls = Object.assign({}, params || {})
  }

  function host() {
    return document.getElementById('panels')
  }

  function buildPanels(spec) {
    const container = host()
    while (container.firstChild) container.removeChild(container.firstChild)

    // A new scene: the cached page snapshot and the pending capture belong to the panes that
    // were just removed, so every new Container has to sample the page again.
    Container.instances.length = 0
    Container.pageSnapshot = null
    Container.isCapturing = false
    Container.waitingForSnapshot = []

    return spec.map(function (rect) {
      const pane = new Container({
        borderRadius: Math.max(2, rect.r || 0),
        type: 'rounded',
        tintOpacity: window.glassControls.tintOpacity || 0.2
      })

      const element = pane.element
      element.style.position = 'absolute'
      element.style.left = rect.x + 'px'
      element.style.top = rect.y + 'px'
      element.style.width = Math.max(1, rect.w) + 'px'
      element.style.height = Math.max(1, rect.h) + 'px'
      element.style.boxShadow = 'none'
      container.appendChild(element)
      pane.updateSizeFromDOM()
      return pane
    })
  }

  function redraw() {
    Container.instances.forEach(function (pane) {
      if (typeof pane.render === 'function') pane.render()
    })
  }

  const api = {
    panes: [],

    ready: function (payload) {
      try {
        const data = typeof payload === 'string' ? JSON.parse(payload) : payload
        applyControls(data.params)

        const wallpaper = document.getElementById('wallpaper')
        const build = function () {
          api.panes = buildPanels(data.panels || [])
          if (window.launcherGlassBridge) window.launcherGlassBridge.onReady()
        }

        if (!data.wallpaper) {
          build()
          return
        }

        wallpaper.onload = build
        wallpaper.onerror = build
        wallpaper.src = data.wallpaper
        if (wallpaper.complete && wallpaper.naturalWidth > 0) build()
      } catch (error) {
        console.error('liquid glass: could not build the panes', error)
      }
    },

    controls: function (params) {
      applyControls(params)
      redraw()
    }
  }

  window.launcherGlass = api
})()
