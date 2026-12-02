package tv.carateen.app

/** Scripts injectés dans les pages des sites (repris tels quels de la version iOS, générés depuis le Swift). */
object Scripts {
    val CARDS = """
    (function () {
      var store = window.__csCards = window.__csCards || {};
      var progRx = /\/watch\/(sp\/)?\d+\/?${'$'}/i;
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }

      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (!h || h.indexOf(location.origin) !== 0 || !progRx.test(h.split(/[?#]/)[0])) return;

        var el = a.querySelector('.line-clamp-2');
        var t = clean(el && el.textContent);
        if (!t) { var im = a.querySelector('img[alt]'); t = clean(im && im.getAttribute('alt')); }
        if (!t) t = clean(a.getAttribute('title') || a.getAttribute('aria-label'));

        var p = '';
        var img = a.querySelector('img.show-card-bg') || a.querySelector('img:not([src*="logo"])');
        if (img) {
          var v = img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || '';
          if (!v) {
            var ss = img.getAttribute('srcset') || '';
            if (ss) v = ss.split(',')[0].trim().split(/\s+/)[0];
          }
          if (v && v.indexOf('data:') !== 0) {
            try { p = new URL(v, location.href).href; } catch (e) {}
          }
        }

        var cat = '';
        a.querySelectorAll('.show-card-collapsable-optional small').forEach(function (s) {
          var x = clean(s.textContent);
          if (x && x !== '•') cat += (cat ? ' • ' : '') + x;
        });
        var n = 0;
        a.querySelectorAll('small').forEach(function (s) {
          var m = clean(s.textContent).match(/^(\d+)\s*حلقة/);
          if (m && !n) n = parseInt(m[1], 10);
        });

        var c = store[h] || (store[h] = { title: '', href: h, poster: '', category: '', episodeCount: 0 });
        if (!c.title && t) c.title = t;
        if (!c.poster && p) c.poster = p;
        if (!c.category && cat) c.category = cat;
        if (!c.episodeCount && n) c.episodeCount = n;
      });

      var out = [];
      for (var k in store) { if (store[k].title) out.push(store[k]); }
      return JSON.stringify(out);
    })()
""".trimIndent()

    val LOAD_ALL = """
    (function () {
      var b = document.getElementById('loadAllButton');
      if (b) { b.click(); return 1; }
      return 0;
    })()
""".trimIndent()

    val EPISODES = """
    (function () {
      var seen = {}, out = [];
      var rx = /\/watch\/(?:sp\/)?(\d+)\/(\d+)/;
      var cur = (location.pathname.match(/\/watch\/(?:sp\/)?(\d+)/) || [])[1];
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }

      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (h.indexOf(location.origin) !== 0 || seen[h]) return;
        var m = h.match(rx);
        if (!m || m[1] !== cur) return;

        var t = '';
        var els = a.querySelectorAll('small,span,p,h1,h2,h3,h4,h5,h6');
        for (var i = 0; i < els.length; i++) {
          var x = clean(els[i].textContent);
          if (/حلقة|episode/i.test(x)) { t = x; break; }
        }
        if (!t) t = clean(a.textContent);
        if (!t) return;

        seen[h] = 1;
        out.push({ title: t, href: h });
      });
      return JSON.stringify(out);
    })()
""".trimIndent()

    val SNIFFER = """
    (function () {
      if (window.__cs) return; window.__cs = true;
      var mediaRx = /\.(m3u8|mp4|webm|mkv|mov)(\?|#|${'$'})|videoplayback/i;

      function post(u) {
        try {
          window.CSNative.sniff(u, location.href, '');
        } catch (e) {}
      }

      function check(u) {
        try {
          if (typeof u !== 'string' || !u || u.indexOf('blob:') === 0 || u.indexOf('javascript:') === 0) return;
          var abs = new URL(u, location.href).href;
          if (mediaRx.test(abs)) {
            window.__csFound = true;
            post(abs);
          }
        } catch (e) {}
      }

      var of = window.fetch;
      if (of) {
        window.fetch = function (i) {
          try { check(typeof i === 'string' ? i : (i && i.url)); } catch (e) {}
          return of.apply(this, arguments);
        };
      }

      var ox = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function (m, u) {
        check(u);
        return ox.apply(this, arguments);
      };

      function triggerClick(el) {
        if (!el) return;
        try {
          var r = el.getBoundingClientRect();
          var cx = r.left + r.width / 2;
          var cy = r.top + r.height / 2;
          ['pointerdown', 'mousedown', 'mouseup', 'click'].forEach(function (ev) {
            el.dispatchEvent(new MouseEvent(ev, { bubbles: true, cancelable: true, clientX: cx, clientY: cy }));
          });
          if (typeof el.click === 'function') el.click();
        } catch (e) {}
      }

      var clickedVideo = false;

      setInterval(function () {
        document.querySelectorAll('video,source').forEach(function (v) {
          check(v.currentSrc);
          check(v.src);
          if (v.tagName === 'VIDEO') {
            if (!clickedVideo) {
              clickedVideo = true;
              triggerClick(v);
            }
            if (v.paused) {
              v.muted = true;
              var p = v.play();
              if (p && p.catch) p.catch(function () {});
            }
          }
        });

        var playSelectors = [
          '.vjs-big-play-button',
          '.jw-icon-display',
          '.plyr__control--overlaid',
          '[aria-label*="Play" i]',
          '[title*="Play" i]',
          '.play-button',
          '.btn-play',
          '.play',
          '#play',
          'button[class*="play" i]',
          'div[class*="play" i]'
        ];
        document.querySelectorAll(playSelectors.join(',')).forEach(function (b) {
          if (!b.dataset.__csClicked) {
            b.dataset.__csClicked = '1';
            triggerClick(b);
          }
        });
        // Cadres (iframes) : adresse remontée pour le diagnostic, et traitée comme vidéo si c'est un fichier
        document.querySelectorAll('iframe[src]').forEach(function (f) {
          if (f.dataset.__csFr) return;
          f.dataset.__csFr = '1';
          try {
            var fu = new URL(f.getAttribute('src'), location.href).href;
            window.CSNative.sniff(fu, location.href, 'frame');
            check(fu);
          } catch (e) {}
        });
        // Sélecteurs de lecteur (ex. Arabic Toons : « المشغل 1 / 2 / 3 ») : on essaie le suivant toutes les 7 s tant que rien n'est trouvé
        if (window.top === window && !window.__csFound) {
          window.__csTick = (window.__csTick || 0) + 1;
          var idx = Math.floor(window.__csTick * 0.6 / 7);
          var prx = /^المشغل\s*[0-9١-٣]+${'$'}/;
          var btns = [];
          document.querySelectorAll('button,a,li,span,div,label').forEach(function (b) {
            var t = (b.textContent || '').replace(/\s+/g, ' ').trim();
            if (!prx.test(t)) return;
            for (var i = 0; i < b.children.length; i++) {
              if (prx.test((b.children[i].textContent || '').replace(/\s+/g, ' ').trim())) return;
            }
            btns.push(b);
          });
          var target = btns[idx];
          if (target && !target.dataset.__csPl) {
            target.dataset.__csPl = '1';
            triggerClick(target);
            var c = target.closest('button,a,li,[onclick]');
            if (c && c !== target) triggerClick(c);
          }
        }
      }, 600);
    })();
""".trimIndent()

    val MUTE_MEDIA = """
    (function () {
      try {
        function mute(el) { try { el.muted = true; el.defaultMuted = true; el.setAttribute('muted', ''); el.volume = 0; } catch (x) {} }
        new MutationObserver(function (ms) {
          ms.forEach(function (m) { m.addedNodes.forEach(function (n) {
            if (n.nodeType !== 1) return;
            if (n.matches && n.matches('video,audio')) mute(n);
            if (n.querySelectorAll) n.querySelectorAll('video,audio').forEach(mute);
          }); });
        }).observe(document, { childList: true, subtree: true });
        var origCreate = document.createElement;
        document.createElement = function (t) { var el = origCreate.apply(document, arguments); if (/^(video|audio)${'$'}/i.test(t)) mute(el); return el; };
        var P = HTMLMediaElement.prototype, orig = P.play;
        P.play = function () { try { this.muted = true; this.volume = 0; } catch (e) {} return orig.apply(this, arguments); };
        document.addEventListener('play', function (e) { try { e.target.muted = true; e.target.volume = 0; } catch (x) {} }, true);
        document.addEventListener('volumechange', function (e) { try { if (!e.target.muted) e.target.muted = true; } catch (x) {} }, true);
      } catch (e) {}
    })();
""".trimIndent()

    val CARTOONY_CARDS = """
    (function () {
      var store = window.__csCards = window.__csCards || {};
      var skipRx = /\/(login|signin|signup|register|account|profile|search|about|contact|privacy|terms|dmca|faq|help|live|favorites|favourites|history|watchlist|settings|assets|static|cdn-cgi)(\/|${'$'})/i;
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }

      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (!h || h.indexOf(location.origin) !== 0) return;
        var path = h.split(/[?#]/)[0].slice(location.origin.length);
        if (path.replace(/\//g, '') === '' || skipRx.test(path)) return;
        if (a.closest('header,nav,footer')) return;

        var img = a.querySelector('img');
        var p = '';
        if (img) {
          var v = img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || img.getAttribute('data-lazy-src') || '';
          if (!v) {
            var ss = img.getAttribute('srcset') || '';
            if (ss) v = ss.split(',')[0].trim().split(/\s+/)[0];
          }
          if (v && v.indexOf('data:') !== 0) { try { p = new URL(v, location.href).href; } catch (e) {} }
        } else {
          var bgEl = a.querySelector('[style*="background-image"]');
          var m = bgEl && (bgEl.getAttribute('style') || '').match(/url\((['"]?)(.*?)\1\)/);
          if (m && m[2]) { try { p = new URL(m[2], location.href).href; } catch (e) {} }
        }
        if (!img && !p) return;

        var t = '';
        var hd = a.querySelector('h1,h2,h3,h4,h5,h6,.line-clamp-2,.title,[class*="title" i]');
        t = clean(hd && hd.textContent);
        if (!t && img) t = clean(img.getAttribute('alt'));
        if (!t) t = clean(a.getAttribute('title') || a.getAttribute('aria-label'));
        if (!t) t = clean(a.textContent);
        if (!t) return;

        var n = 0;
        a.querySelectorAll('small,span').forEach(function (s) {
          var mm = clean(s.textContent).match(/^(\d+)\s*(حلقة|حلقات|episodes?)/i);
          if (mm && !n) n = parseInt(mm[1], 10);
        });

        var c = store[h] || (store[h] = { title: '', href: h, poster: '', category: '', episodeCount: 0 });
        if (!c.title && t) c.title = t;
        if (!c.poster && p) c.poster = p;
        if (!c.episodeCount && n) c.episodeCount = n;
      });

      var out = [];
      for (var k in store) { if (store[k].title) out.push(store[k]); }
      return JSON.stringify(out);
    })()
""".trimIndent()

    val CARTOONY_LOAD_ALL = """
    (function () {
      var rx = /(عرض|إظهار|اظهار|تحميل)\s*(المزيد|الكل|جميع)|^\s*المزيد\s*${'$'}|load more|show more/i;
      var els = document.querySelectorAll('button,[role="button"],a');
      for (var i = 0; i < els.length; i++) {
        var el = els[i];
        if (el.tagName === 'A') {
          var hr = el.getAttribute('href') || '';
          if (hr && hr !== '#' && hr.indexOf('javascript:') !== 0) continue;
        }
        var t = (el.textContent || '').replace(/\s+/g, ' ').trim();
        if (t && t.length < 40 && rx.test(t)) { el.click(); return 1; }
      }
      return 0;
    })()
""".trimIndent()

    val CARTOONY_EPISODES = """
    (function () {
      var cur = location.href.split('#')[0];
      var base = cur.split(/[?#]/)[0].replace(/\/+${'$'}/, '');
      var epRx = /حلقة|الحلقة|episode|\bep\b|\/ep[-_\/]?\d+|[?&]ep(isode)?=\d+/i;
      var t0 = window.__epT0 = window.__epT0 || Date.now();
      var seen = {}, cand = [];
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }

      // Bloc « séries similaires » (مسلسلات مشابهة) : ce ne sont pas des épisodes de cette page
      var sim = [];
      [].slice.call(document.querySelectorAll('h1,h2,h3,h4,h5,h6,div,span,p')).forEach(function (h) {
        if (h.children.length || h.textContent.length > 40 || !/مشابه|similar|related/i.test(h.textContent)) return;
        var box = h.parentElement;
        for (var d = 0; box && d < 5; d++) {
          if (box.querySelectorAll('a[href*="/watch/"]').length >= 3) break;
          box = box.parentElement;
        }
        if (box) [].slice.call(box.querySelectorAll('a[href]')).forEach(function (a) { sim.push(a); });
      });
      var sug = [], sseen = {};
      sim.forEach(function (a) {
        var h = a.href;
        if (h.indexOf(location.origin) !== 0 || sseen[h]) return;
        var im = a.querySelector('img');
        if (!im) return;
        sseen[h] = 1;
        var t = clean(im.getAttribute('alt') || a.getAttribute('aria-label') || a.getAttribute('title') || a.textContent);
        sug.push({ title: t || 'Série', href: h, poster: im.currentSrc || im.getAttribute('src') || im.getAttribute('data-src') || '' });
      });
      window.__csSuggest = sug;

      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (h.indexOf(location.origin) !== 0 || seen[h] || h.split('#')[0] === cur) return;
        if (a.closest('header,nav,footer') || sim.indexOf(a) >= 0) return;

        var t = '';
        var els = a.querySelectorAll('small,span,p,h1,h2,h3,h4,h5,h6');
        for (var i = 0; i < els.length; i++) {
          var x = clean(els[i].textContent);
          if (/حلقة|episode/i.test(x)) { t = x; break; }
        }
        if (!t) t = clean(a.textContent);
        if (!t) { var im = a.querySelector('img[alt]'); t = clean(im && im.getAttribute('alt')); }
        if (!t) return;

        seen[h] = 1;
        cand.push({ title: t, href: h, ep: epRx.test(t) || epRx.test(h), child: h.indexOf(base + '/') === 0 });
      });

      var eps = cand.filter(function (c) { return c.ep; });
      if (!eps.length) eps = cand.filter(function (c) { return c.child; });
      // Écarte les épisodes d'autres séries : l'adresse doit contenir le numéro de la série
      var idm = location.pathname.match(/\/(\d+)(?:\/|${'$'})/);
      if (idm) {
        var idRx = new RegExp('(^|[\\/=?&_-])' + idm[1] + '(${'$'}|[\\/&?#_-])');
        var own = eps.filter(function (c) { return idRx.test(c.href.slice(location.origin.length)); });
        if (own.length >= 2) eps = own;
      }
      // Aucun épisode : c'est un film (la page elle-même se lit). On laisse 5 s à la liste pour s'afficher avant de conclure.
      if (!eps.length) {
        if (Date.now() - t0 < 5000) return '[]';
        return JSON.stringify([{ title: 'Film', href: cur }]);
      }
      return JSON.stringify(eps.map(function (c) { return { title: c.title, href: c.href }; }));
    })()
""".trimIndent()

    val NAKANIME_CARDS = """
    (function () {
      var store = window.__csCards = window.__csCards || {};
      var seriesRx = /^\/anime\/(\d+)(?:\/([^\/]*))?\/?${'$'}/;
      var genericRx = /^(voir|regarder|lire|watch|détails?|details?|fiche|plus d|en savoir)/i;
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }
      function good(t) { return t && t.length > 1 && !genericRx.test(t); }
      function slugTitle(s) {
        var x = s || '';
        try { x = decodeURIComponent(x); } catch (e) {}
        return x.replace(/[-_]+/g, ' ').trim().replace(/\b\w/g, function (c) { return c.toUpperCase(); });
      }
      function pathOf(h) { return h.split(/[?#]/)[0].slice(location.origin.length); }
      function idsIn(el) {
        var o = {};
        el.querySelectorAll('a[href]').forEach(function (x) {
          var mm = pathOf(x.href).match(seriesRx);
          if (mm) o[mm[1]] = 1;
        });
        return Object.keys(o).length;
      }

      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (!h || h.indexOf(location.origin) !== 0) return;
        var m = pathOf(h).match(seriesRx);
        if (!m || m[2] === 'season' || m[2] === 'episode') return;
        if (a.closest('header,nav,footer')) return;

        // Carte = plus grand parent qui ne contient QUE cette fiche (le bouton « Voir la fiche » et l'affiche sont souvent des liens frères)
        var box = a, up = a.parentElement, lvl = 0;
        while (up && up !== document.body && lvl < 4 && idsIn(up) <= 1) { box = up; up = up.parentElement; lvl++; }

        var img = a.querySelector('img') || box.querySelector('img');
        var p = '';
        if (img) {
          var v = img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || img.getAttribute('data-lazy-src') || '';
          if (!v) {
            var ss = img.getAttribute('srcset') || '';
            if (ss) v = ss.split(',')[0].trim().split(/\s+/)[0];
          }
          if (v && v.indexOf('data:') !== 0) { try { p = new URL(v, location.href).href; } catch (e) {} }
        } else {
          var bgEl = box.querySelector('[style*="background-image"]');
          var bm = bgEl && (bgEl.getAttribute('style') || '').match(/url\((['"]?)(.*?)\1\)/);
          if (bm && bm[2]) { try { p = new URL(bm[2], location.href).href; } catch (e) {} }
        }

        var hd = box.querySelector('h1,h2,h3,h4,h5,h6,[class*="title" i],[class*="name" i]');
        var t = clean(hd && hd.textContent);
        if (!good(t) && img) t = clean(img.getAttribute('alt'));
        if (!good(t)) t = clean(a.getAttribute('title') || a.getAttribute('aria-label'));
        if (!good(t)) t = clean(a.textContent);
        if (!good(t) || t.length > 120) t = '';

        var n = 0;
        var cm = clean(box.textContent).match(/(\d+)\s*(épisodes?|episodes?|eps?\b)/i);
        if (cm) n = parseInt(cm[1], 10);

        // clé préfixée : une clé purement numérique serait réordonnée par JavaScript (ordre croissant) au lieu de l'ordre du site
        var key = 'a' + m[1];
        var c = store[key] || (store[key] = { title: '', href: h.split('#')[0], poster: '', category: '', episodeCount: 0, slug: m[2] || '' });
        if (!c.title && t) c.title = t;
        if (!c.poster && p) c.poster = p;
        if (!c.episodeCount && n) c.episodeCount = n;
        if (m[2] && h.split('#')[0].length > c.href.length) c.href = h.split('#')[0];
      });

      var out = [];
      for (var k in store) {
        if (!store[k].title && store[k].slug) store[k].title = slugTitle(store[k].slug);
        if (store[k].title) out.push(store[k]);
      }
      return JSON.stringify(out);
    })()
""".trimIndent()

    val NAKANIME_EPISODES = """
    (function () {
      var epRx = /^\/anime\/(\d+)(?:\/[^\/]+)?\/season\/(\d+)\/episode\/(\d+)\/?${'$'}/;
      // fiche ouverte directement (/anime/<id>…) ou en superposition du catalogue (/catalog?overlay=%2Fanime%2F<id>%2F<slug>)
      var ov = '';
      try { ov = new URLSearchParams(location.search).get('overlay') || ''; } catch (e) {}
      var cur = location.pathname.match(/^\/anime\/(\d+)/) || ov.match(/^\/anime\/(\d+)/);
      var id = cur ? cur[1] : '';
      // Menu des saisons (« East Blue — 61 épisodes », « Alabasta — 82 épisodes »…) : lu une fois, le menu est ouvert puis refermé
      function readSeasons() {
        if (window.__csSeasons && window.__csSeasons.length) return window.__csSeasons;
        var found = [], names = {};
        document.querySelectorAll('*').forEach(function (el) {
          if (el.children.length > 6) return;
          var t = (el.innerText || '').trim();
          var m = t.match(/^([^\n]{2,80})\n+\s*(\d{1,4})\s*[ée]pisodes?${'$'}/i);
          if (m && !names[m[1]]) { names[m[1]] = 1; found.push({ name: m[1].trim(), count: parseInt(m[2], 10) }); }
        });
        if (found.length >= 2) {
          window.__csSeasons = found;
          try { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); } catch (e) {}
          return found;
        }
        if (!window.__csOpened) {
          var tab = null;
          document.querySelectorAll('button,[role="tab"],a,div').forEach(function (e) {
            if (!tab && /Saisons?\s*(&|et)\s*[ÉéEe]pisodes?/i.test(e.innerText || '') && (e.innerText || '').length < 40) tab = e;
          });
          if (!tab || /\/episode\//.test(location.pathname)) return [];   // jamais de clic hors de la fiche (pages d'épisode : lecteur, « Signaler un problème »…)
          var top = tab.getBoundingClientRect().top + window.scrollY;
          var cands = Array.prototype.slice.call(document.querySelectorAll('[aria-haspopup],[role="combobox"],button,[role="button"]'));
          for (var i = 0; i < cands.length; i++) {
            var r = cands[i].getBoundingClientRect(), tx = (cands[i].innerText || '').trim();
            if (r.width > 180 && tx.length > 1 && tx.length < 60 && (r.top + window.scrollY) > top) {
              window.__csOpened = 1;
              try { cands[i].click(); } catch (e) {}
              break;
            }
          }
        }
        return [];
      }
      var seen = {}, list = [];
      function add(season, episode, href) {
        if (!isFinite(season) || !isFinite(episode) || seen[href]) return;
        seen[href] = 1;
        list.push({ season: season, episode: episode, href: href });
      }

      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (!h || h.indexOf(location.origin) !== 0) return;
        var clean = h.split(/[?#]/)[0];
        var path = clean.slice(location.origin.length);
        var m = path.match(epRx);
        if (m) { if (!id || m[1] === id) add(parseInt(m[2], 10), parseInt(m[3], 10), clean); return; }
        // variante tolérante : /anime/<id>/…/episode-12 ou …/ep/12 (saison 1 par défaut)
        var g = path.match(/^\/anime\/(\d+)\/.*?(?:épisode|episode|ep)[-\/]?(\d+)/i);
        if (g && (!id || g[1] === id)) {
          var sm = path.match(/season[-\/]?(\d+)/i);
          add(sm ? parseInt(sm[1], 10) : 1, parseInt(g[2], 10), clean);
        }
      });

      // Données intégrées (JSON de l'application, liens de routeur sans <a>) : adresses d'épisodes présentes dans le code de la page
      if (!list.length && id) {
        var html = document.documentElement ? document.documentElement.innerHTML : '';
        var re = /\\?\/anime\\?\/(\d+)(?:\\?\/[^"'\s<>\\\/]+)?\\?\/season\\?\/(\d+)\\?\/episode\\?\/(\d+)/g;
        var mm;
        while ((mm = re.exec(html)) !== null) {
          if (mm[1] === id) add(parseInt(mm[2], 10), parseInt(mm[3], 10), location.origin + '/anime/' + id + '/season/' + mm[2] + '/episode/' + mm[3]);
        }
      }

      // Numérotation continue (ex. l'épisode 82 ouvre la saison 2) : le nombre annoncé dans l'onglet « Saisons & Épisodes 1181 »
      // permet de compléter la liste. Les liens réellement trouvés gardent leur adresse ; les manquants → /season/1/episode/<n>.
      var txt = document.body ? document.body.innerText : '';
      var cm = txt.match(/Saisons?\s*(?:&|et)\s*[ÉéEe]pisodes?\s*(\d{1,5})/i) || txt.match(/(\d{1,5})\s*[ÉéEe]pisodes?\b/i);
      var total = cm ? parseInt(cm[1], 10) : 0;
      var filled = false;
      var seasonInfo = readSeasons();
      window.__csTry = (window.__csTry || 0) + 1;
      // le menu s'ouvre au premier passage : on laisse quelques passages avant de se contenter du nombre total
      if (!seasonInfo.length && total > 0 && window.__csTry < 6 && !/Regarder le film/i.test(txt)) return '[]';
      if (id && seasonInfo.length >= 2) {
        var start = 1;
        var byEp = {};
        list.forEach(function (e) { byEp[e.episode] = e.href; });
        var out = [];
        seasonInfo.forEach(function (sn, idx) {
          for (var n = start; n < start + sn.count; n++) {
            var h = byEp[n] || (location.origin + '/anime/' + id + '/season/' + (idx + 1) + '/episode/' + n);
            out.push({ title: 'Épisode ' + n + ' · ' + sn.name, href: h });
          }
          start += sn.count;
        });
        return JSON.stringify(out);
      }
      if (id && total > 0 && total <= 5000) {
        var have = {};
        list.forEach(function (e) { have[e.episode] = 1; });
        for (var k = 1; k <= total; k++) {
          if (!have[k]) add(1, k, location.origin + '/anime/' + id + '/season/1/episode/' + k);
        }
        filled = true;
      }

      // Film (ou spécial) : pas d'épisodes, un bouton « Regarder le film » qui mène à /anime/<id>/watch
      if (!list.length && id && /Regarder le film/i.test(txt)) {
        return JSON.stringify([{ title: 'Film', href: location.origin + '/anime/' + id + '/watch' }]);
      }

      list.sort(function (x, y) { return (x.season - y.season) || (x.episode - y.episode); });
      if (filled) list.sort(function (x, y) { return x.episode - y.episode; });
      var seasons = {};
      list.forEach(function (e) { seasons[e.season] = 1; });
      var multi = !filled && Object.keys(seasons).length > 1;
      return JSON.stringify(list.map(function (e) {
        return { title: 'Épisode ' + e.episode + (multi ? ' · Saison ' + e.season : ''), href: e.href };
      }));
    })()
""".trimIndent()

    val ANISAMA_EPISODES = """
    (function () {
      var m = location.pathname.match(/^\/catalogue\/([^\/]+)/);
      if (!m) return '[]';
      var slug = m[1].replace(/[.*+?^${'$'}{}()|[\]\\]/g, '\\${'$'}&');
      var st = window.__anis = window.__anis || { eps: {}, segs: {}, fetched: {}, pending: 0, started: false };
      // La saison est un segment d'adresse : « saison-2 » ou un nom de saga (« saga-1-east-blue-episode-1-a-61 »)
      var epRx = new RegExp('^/catalogue/' + slug + '/([^/]+)/episode-(\\d+)/(vf|vostfr)/?${'$'}');
      var segRx = new RegExp('^/catalogue/' + slug + '/([^/]+)/?${'$'}');
      function scan(doc, base) {
        doc.querySelectorAll('a[href]').forEach(function (a) {
          var u; try { u = new URL(a.getAttribute('href'), base); } catch (e) { return; }
          if (u.origin !== location.origin) return;
          var e = u.pathname.match(epRx);
          if (e) {
            st.segs[e[1]] = 1;
            var k = e[1] + '|' + e[2];
            var prev = st.eps[k];
            var want = window.__anisLang === 'vostfr' ? 'vostfr' : 'vf';
            if (!prev || (e[3] === want && prev.lang !== want)) st.eps[k] = { seg: e[1], episode: parseInt(e[2], 10), lang: e[3], href: u.origin + u.pathname };
            return;
          }
          var s2 = u.pathname.match(segRx);
          if (s2 && !/^episode-/.test(s2[1])) st.segs[s2[1]] = 1;
        });
      }
      function hasEps(seg) { return Object.keys(st.eps).some(function (k) { return st.eps[k].seg === seg; }); }
      if (!st.started) {
        st.started = true;
        scan(document, location.href);
        var cs = location.pathname.match(/^\/catalogue\/[^\/]+\/([^\/]+)/);
        if (cs) st.segs[cs[1]] = 1;
        // La fiche de la série ne montre souvent qu'un épisode (le « Regarder l'épisode 1 ») : on lit toujours la page de chaque saison
        var here = location.pathname;
        var segs = Object.keys(st.segs).filter(function (g) { return here !== '/catalogue/' + m[1] + '/' + g + '/'; }).slice(0, 40);
        if (!segs.length && !Object.keys(st.eps).length) segs = ['saison-1'];
        segs.forEach(function (g) {
          var url = location.origin + '/catalogue/' + m[1] + '/' + g + '/';
          if (st.fetched[url]) return;
          st.fetched[url] = 1; st.pending++;
          fetch(url, { credentials: 'include' }).then(function (r) { return r.text(); }).then(function (t) {
            scan(new DOMParser().parseFromString(t, 'text/html'), url);
          }).catch(function () {}).then(function () { st.pending--; });
        });
      }
      if (st.pending > 0) return '[]';
      var list = Object.keys(st.eps).map(function (k) { return st.eps[k]; });
      // saisons dans l'ordre du premier épisode (numérotation continue sur One Piece, sagas)
      var first = {};
      list.forEach(function (e) { if (first[e.seg] === undefined || e.episode < first[e.seg]) first[e.seg] = e.episode; });
      function rank(seg) {
        var n = seg.match(/^saison-(\d+)${'$'}/);
        if (n) return parseInt(n[1], 10);
        if (/^film/.test(seg)) return 1000;
        if (/^(oav|ova|oad)/.test(seg)) return 1001;
        return 2000;
      }
      // numérotation continue (sagas One Piece) : premier épisode d'abord ; sinon saisons, puis film, puis OAV
      list.sort(function (a, b) {
        return (first[a.seg] - first[b.seg]) || (rank(a.seg) - rank(b.seg)) || (a.seg < b.seg ? -1 : a.seg > b.seg ? 1 : 0) || (a.episode - b.episode);
      });
      function label(seg) {
        var n = seg.match(/^saison-(\d+)${'$'}/);
        if (n) return 'Saison ' + n[1];
        var t = seg.replace(/-episode-\d+-a-\d+${'$'}/, '').replace(/-/g, ' ');
        if (/^(oav|ova|oad)${'$'}/.test(seg)) return seg.toUpperCase();
        return t.charAt(0).toUpperCase() + t.slice(1);
      }
      var multi = Object.keys(first).length > 1;
      return JSON.stringify(list.map(function (e) {
        return { title: 'Épisode ' + e.episode + (multi ? ' · ' + label(e.seg) : '') + (e.lang === 'vostfr' ? ' (VOSTFR)' : ''), href: e.href };
      }));
    })()
""".trimIndent()

    val CLICK_PLAY = """
    (function () {
      var els = [].slice.call(document.querySelectorAll('button,a,[role=button]'));
      for (var i = 0; i < els.length; i++) {
        var t = (els[i].innerText || '').trim();
        if (/regarder/i.test(t) && t.length < 40 && els[i].getClientRects().length) { els[i].click(); return 'clic'; }
      }
      return 'rien';
    })()
""".trimIndent()

    val PICK_HOST = """
    function (host) {
      var rx = new RegExp('^\\s*' + host + '\\s*${'$'}', 'i');
      var sels = [].slice.call(document.querySelectorAll('select'));
      for (var i = 0; i < sels.length; i++) {
        for (var j = 0; j < sels[i].options.length; j++) {
          if (rx.test(sels[i].options[j].text) || rx.test(sels[i].options[j].value)) {
            sels[i].selectedIndex = j;
            sels[i].dispatchEvent(new Event('input', { bubbles: true }));
            sels[i].dispatchEvent(new Event('change', { bubbles: true }));
            return 'select';
          }
        }
      }
      var els = [].slice.call(document.querySelectorAll('button,a,li,[role=option],[role=menuitem],div,span'));
      var best = null;
      els.forEach(function (e) {
        if (!rx.test((e.innerText || '').trim()) || !e.getClientRects().length) return;
        if (!best || e.innerText.length <= best.innerText.length) best = e;
      });
      if (best) { best.click(); return 'clic'; }
      return 'introuvable';
    }
""".trimIndent()

    val FRANIME_EPISODES = """
    (function () {
      var u = new URL(location.href);
      var s = u.searchParams.get('s') || '1';
      var id = u.searchParams.get('anime_id') || '';
      if (!id) {
        var a = document.querySelector('a[href*="anime_id="]');
        if (a) { try { id = new URL(a.href, location.href).searchParams.get('anime_id') || ''; } catch (e) {} }
      }
      var lang = window.__frLang === 'vostfr' ? 'vostfr' : 'vf';
      var best = null, bestScore = 0;
      [].slice.call(document.querySelectorAll('select')).forEach(function (el) {
        var score = [].slice.call(el.options).filter(function (o) { return /pisode|^\s*(ep\.?\s*)?\d+\s*${'$'}/i.test(o.text); }).length;
        if (score > bestScore) { best = el; bestScore = score; }
      });
      if (!best) return '[]';
      var out = [], seen = {};
      [].slice.call(best.options).forEach(function (o, i) {
        var m = (o.text || '').match(/\d+/);
        var n = m ? parseInt(m[0], 10) : (i + 1);
        if (seen[n]) return;
        seen[n] = 1;
        var href = u.origin + u.pathname + '?s=' + s + '&ep=' + n + '&lang=' + lang + (id ? '&anime_id=' + id : '');
        out.push({ title: 'Épisode ' + n, href: href });
      });
      return JSON.stringify(out);
    })()
""".trimIndent()

    val NEXT_PAGE = """
    (function () {
      var cur = location.href.split('#')[0];
      var link = document.querySelector('a[rel="next"]');
      if (link && link.href && link.href.split('#')[0] !== cur) return link.href;

      var rx = /^(suivant|next|›|»|>|→|التالي)${'$'}/i;
      var anchors = Array.prototype.slice.call(document.querySelectorAll('a[href]'));
      var cands = anchors.filter(function (x) {
        var t = (x.textContent || '').replace(/\s+/g, ' ').trim();
        var al = (x.getAttribute('aria-label') || '').trim();
        return (rx.test(t) || rx.test(al) || /(^|\s)(next|suivant)(\s|${'$'})/i.test(x.className || ''))
          && x.href && x.href.split('#')[0] !== cur && x.origin === location.origin && !x.closest('footer');
      });
      if (cands.length) return cands[0].href;

      var m = cur.match(/([?&]page=)(\d+)/);
      var n = m ? parseInt(m[2], 10) + 1 : 2;
      var key = m ? m[1] + n : 'page=' + n;
      var byParam = anchors.filter(function (x) { return x.href.indexOf(key) >= 0 && x.origin === location.origin; });
      if (byParam.length) return byParam[0].href;

      var p = cur.match(/\/page\/(\d+)/);
      var q = p ? parseInt(p[1], 10) + 1 : 2;
      var byPath = anchors.filter(function (x) { return x.href.indexOf('/page/' + q) >= 0 && x.origin === location.origin; });
      return byPath.length ? byPath[0].href : '';
    })()
""".trimIndent()
}
