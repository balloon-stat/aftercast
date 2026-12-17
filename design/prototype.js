(() => {
  const defaults = {
    screen: "home",
    dark: false,
    playing: false,
    position: 228,
    speedIndex: 0,
    subscribed: true,
    activityTab: "subscriptions",
    addedShows: [],
    searchOpen: false,
    currentTitle: "12月17日のニュース",
    currentShow: "今日のニュース読み上げ",
    showPriority: "highest"
  };

  const speeds = [1.0, 1.25, 1.5, 2.0];
  const notes = {
    home: {
      title: "ホーム",
      body: "Google Podcasts後期のエピソード一覧に寄せ、購読番組の大きなアートワークは置かず、エピソードから始まる構成にしています。",
      items: [
        "購読番組の一覧は購読タブに置く",
        "再生ボタンに時間または残り時間を表示",
        "下部タブはホーム、購読、ライブラリ"
      ]
    },
    subscribe: {
      title: "購読",
      body: "購読中の番組を角丸四角のアイコンで3列に並べ、下の入力欄から番組名やRSSのURLで候補を探せる画面です。",
      items: [
        "番組アイコンは左上から3列のタイル状に並ぶ",
        "最後の追加アイコンを押すと検索窓と候補が表示される",
        "RSSのURLを入れると、そのフィードを候補として表示"
      ]
    },
    library: {
      title: "ライブラリ",
      body: "端末に保存されたMP3ファイルを、ホーム画面に似たシンプルな一覧で表示する画面です。",
      items: [
        "ファイル名を一覧表示",
        "リストの上から順に再生し、再生中のファイルにしるしを付ける",
        "右側の再生ボタンから再生できる"
      ]
    },
    show: {
      title: "番組詳細",
      body: "番組アートワークと購読ボタンを上部に置き、その下にエピソードを新しい順に並べています。",
      items: [
        "購読、通知、番組設定をひとまとめに表示",
        "日付を左に置いて探しやすくする",
        "再生済み位置とダウンロード状態を表示"
      ]
    },
    player: {
      title: "再生画面",
      body: "大きなアートワークを中心にし、再生操作を画面下半分へ集めています。片手でも押しやすい大きさです。",
      items: [
        "10秒戻る、30秒進むを中央の左右に配置",
        "再生速度とスリープタイマーを同じ列に配置",
        "キュー、保存、共有、詳細は下段に整理"
      ]
    }
  };

  let state = { ...defaults };
  const bridge = window.hatchWidget;

  const phone = document.querySelector("[data-phone]");
  const screens = [...document.querySelectorAll("[data-screen]")];
  const pickerButtons = [...document.querySelectorAll("[data-screen-button]")];
  const navButtons = [...document.querySelectorAll("[data-nav-screen]")];
  const themeButton = document.querySelector("[data-theme-button]");
  const noteTitle = document.querySelector("[data-note-title]");
  const noteBody = document.querySelector("[data-note-body]");
  const noteList = document.querySelector("[data-note-list]");
  const seek = document.querySelector("[data-seek]");
  const currentTime = document.querySelector("[data-current-time]");
  const miniProgress = document.querySelector("[data-mini-progress]");
  const speedButton = document.querySelector("[data-speed-button]");
  const subscribeButton = document.querySelector("[data-subscribe-button]");

  function formatTime(seconds) {
    const minutes = Math.floor(seconds / 60);
    const rest = Math.floor(seconds % 60).toString().padStart(2, "0");
    return `${minutes}:${rest}`;
  }

  function save() {
    if (bridge && typeof bridge.setState === "function") {
      bridge.setState({ ...state });
    }
  }

  function render() {
    screens.forEach((screen) => {
      screen.classList.toggle("is-active", screen.dataset.screen === state.screen);
    });
    pickerButtons.forEach((button) => {
      button.classList.toggle("is-active", button.dataset.screenButton === state.screen);
    });
    navButtons.forEach((button) => {
      button.classList.toggle("is-active", button.dataset.navScreen === state.screen);
    });

    phone.classList.toggle("is-dark", state.dark);
    phone.classList.toggle("is-player", state.screen === "player");
    phone.classList.toggle("is-playing", state.playing);
    themeButton.setAttribute("aria-pressed", String(state.dark));
    themeButton.querySelector("span").textContent = state.dark ? "ライト" : "ダーク";

    const note = notes[state.screen] || notes.home;
    noteTitle.textContent = note.title;
    noteBody.textContent = note.body;
    noteList.replaceChildren(...note.items.map((item) => {
      const li = document.createElement("li");
      li.textContent = item;
      return li;
    }));

    seek.value = state.position;
    currentTime.textContent = formatTime(state.position);
    miniProgress.style.width = `${(state.position / 600) * 100}%`;
    speedButton.textContent = `${speeds[state.speedIndex].toFixed(speeds[state.speedIndex] === 1 ? 1 : 2).replace(/0$/, "")}×`;

    document.querySelector("[data-mini-title]").textContent = state.currentTitle;
    document.querySelector("[data-mini-show]").textContent = state.currentShow;
    document.querySelectorAll("[data-priority]").forEach((button) => {
      const selected = button.dataset.priority === state.showPriority;
      button.classList.toggle("is-selected", selected);
      button.setAttribute("aria-pressed", String(selected));
    });
    subscribeButton.textContent = state.subscribed ? "購読中" : "購読する";
    subscribeButton.setAttribute("aria-pressed", String(state.subscribed));

  document.querySelectorAll("[data-activity-tab]").forEach((button) => {
      button.classList.toggle("is-active", button.dataset.activityTab === state.activityTab);
    });
    document.querySelectorAll("[data-activity-panel]").forEach((panel) => {
      panel.classList.toggle("is-active", panel.dataset.activityPanel === state.activityTab);
    });
    renderCandidates();
    document.querySelectorAll("[data-local-row]").forEach((row) => {
      row.classList.toggle("is-current", row.dataset.localRow === state.currentTitle);
    });
    document.querySelectorAll("[data-priority]").forEach((button) => {
    button.addEventListener("click", () => update({ showPriority: button.dataset.priority }));
  });

  document.querySelectorAll("[data-local-file]").forEach((button) => {
      const isCurrent = button.dataset.localFile === state.currentTitle;
      const icon = button.querySelector("use");
      if (icon) icon.setAttribute("href", isCurrent && state.playing ? "#icon-pause" : "#icon-play");
      button.setAttribute("aria-label", `${button.dataset.localFile}を${isCurrent && state.playing ? "一時停止" : "再生"}`);
    });

    const searchSheet = document.querySelector("[data-search-sheet]");
    const searchBackdrop = document.querySelector("[data-search-backdrop]");
    if (searchSheet) searchSheet.hidden = !state.searchOpen;
    if (searchBackdrop) searchBackdrop.hidden = !state.searchOpen;
  }

  function update(patch) {
    state = { ...state, ...patch };
    render();
    save();
  }

  pickerButtons.forEach((button) => {
    button.addEventListener("click", () => update({ screen: button.dataset.screenButton }));
  });
  navButtons.forEach((button) => {
    button.addEventListener("click", () => update({ screen: button.dataset.navScreen }));
  });
  document.querySelectorAll("[data-go-screen]").forEach((button) => {
    button.addEventListener("click", () => update({ screen: button.dataset.goScreen }));
  });

  themeButton.addEventListener("click", () => update({ dark: !state.dark }));

  document.querySelectorAll("[data-play-toggle]").forEach((button) => {
    button.addEventListener("click", (event) => {
      event.stopPropagation();
      update({ playing: !state.playing });
    });
    button.addEventListener("keydown", (event) => {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        event.stopPropagation();
        update({ playing: !state.playing });
      }
    });
  });

  document.querySelectorAll("[data-skip]").forEach((button) => {
    const skip = (event) => {
      event.stopPropagation();
      const next = Math.max(0, Math.min(600, state.position + Number(button.dataset.skip)));
      update({ position: next });
    };
    button.addEventListener("click", skip);
    button.addEventListener("keydown", (event) => {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        skip(event);
      }
    });
  });

  document.querySelector("[data-mini-player]").addEventListener("click", () => {
    update({ screen: "player" });
  });

  seek.addEventListener("input", () => {
    state = { ...state, position: Number(seek.value) };
    currentTime.textContent = formatTime(state.position);
    miniProgress.style.width = `${(state.position / 600) * 100}%`;
  });
  seek.addEventListener("change", save);

  speedButton.addEventListener("click", () => {
    update({ speedIndex: (state.speedIndex + 1) % speeds.length });
  });

  subscribeButton.addEventListener("click", () => {
    update({ subscribed: !state.subscribed });
  });

  document.querySelectorAll("[data-local-file]").forEach((button) => {
    button.addEventListener("click", () => {
      if (state.currentTitle === button.dataset.localFile) {
        update({ playing: !state.playing });
      } else {
        update({
          currentTitle: button.dataset.localFile,
          currentShow: "端末内のMP3",
          playing: true
        });
      }
    });
  });

  document.querySelectorAll("[data-activity-tab]").forEach((button) => {
    button.addEventListener("click", () => update({ activityTab: button.dataset.activityTab }));
  });
  const candidateCatalog = [
    { id: "space", title: "宇宙の話", publisher: "星空編集部", description: "天文と宇宙開発を短く紹介する番組です。", artClass: "art-culture", artLabel: "宇宙", keywords: "宇宙 天文 星 ロケット" },
    { id: "movie", title: "映画ノート", publisher: "銀幕社", description: "新作と名作を、見どころから振り返ります。", artClass: "art-talk", artLabel: "映画", keywords: "映画 シネマ 作品" },
    { id: "tools", title: "仕事の道具箱", publisher: "道具研究所", description: "アプリや文房具など、仕事の道具を試します。", artClass: "art-science", artLabel: "道具", keywords: "仕事 アプリ 道具 ガジェット" },
    { id: "food", title: "ごはんの記録", publisher: "台所通信", description: "毎日の食事と食材の話を届けます。", artClass: "art-history", artLabel: "ごはん", keywords: "料理 食事 食材 ごはん" }
  ];
  const subscribeInput = document.querySelector("[data-subscribe-input]");
  const candidateList = document.querySelector("[data-candidate-list]");
  const candidateNote = document.querySelector("[data-candidate-note]");
  const subscribedGrid = document.querySelector("[data-subscribed-grid]");
  const subscribedCount = document.querySelector("[data-subscribed-count]");
  let currentCandidates = candidateCatalog.slice(0, 3);

  function candidateFromInput(value) {
    const query = value.trim();
    if (!query) return candidateCatalog.slice(0, 3);
    if (/^https?:\/\//i.test(query) || query.includes(".xml") || query.includes("/feed")) {
      let host = "RSSフィード";
      try { host = new URL(query).hostname; } catch (_) {}
      return [{
        id: `url:${query}`,
        title: "入力したRSSフィード",
        publisher: host,
        description: query,
        artClass: "art-news",
        artLabel: "RSS",
        keywords: query
      }];
    }
    const normalized = query.toLowerCase();
    return candidateCatalog.filter((candidate) =>
      `${candidate.title} ${candidate.publisher} ${candidate.description} ${candidate.keywords}`.toLowerCase().includes(normalized)
    );
  }

  function renderCandidates() {
    if (!candidateList) return;
    candidateList.replaceChildren();
    if (currentCandidates.length === 0) {
      const empty = document.createElement("p");
      empty.className = "candidate-empty";
      empty.textContent = "候補が見つかりませんでした。番組名を変えるか、RSSのURLを入力してください。";
      candidateList.append(empty);
      return;
    }
    currentCandidates.forEach((candidate) => {
      const row = document.createElement("article");
      row.className = "candidate-row";

      const art = document.createElement("div");
      art.className = `art ${candidate.artClass} candidate-art`;
      const artLabel = document.createElement("span");
      artLabel.textContent = candidate.artLabel;
      art.append(artLabel);

      const copy = document.createElement("div");
      copy.className = "candidate-copy";
      const title = document.createElement("h3");
      title.textContent = candidate.title;
      const description = document.createElement("p");
      description.textContent = `${candidate.publisher} ・ ${candidate.description}`;
      copy.append(title, description);

      const button = document.createElement("button");
      button.type = "button";
      button.className = "candidate-subscribe";
      const added = state.addedShows.includes(candidate.id);
      button.textContent = added ? "購読中" : "購読";
      button.disabled = added;
      button.addEventListener("click", () => addSubscription(candidate));

      row.append(art, copy, button);
      candidateList.append(row);
    });
  }

  function addSubscription(candidate) {
    if (state.addedShows.includes(candidate.id)) return;
    state = { ...state, addedShows: [...state.addedShows, candidate.id] };

    const item = document.createElement("button");
    item.type = "button";
    item.className = "show-grid-item";
    item.dataset.goScreen = "show";
    const art = document.createElement("span");
    art.className = `art ${candidate.artClass} show-grid-art`;
    const artLabel = document.createElement("span");
    artLabel.textContent = candidate.artLabel;
    art.append(artLabel);
    const label = document.createElement("span");
    label.textContent = candidate.title;
    item.append(art, label);
    item.addEventListener("click", () => update({ screen: "show" }));

    const addItem = subscribedGrid.querySelector(".add-grid-item");
    subscribedGrid.insertBefore(item, addItem);
    subscribedCount.textContent = `${5 + state.addedShows.length}件`;
    renderCandidates();
    save();
  }

  function searchCandidates() {
    const value = subscribeInput.value.trim();
    currentCandidates = candidateFromInput(value);
    candidateNote.textContent = !value
      ? "RSSのURLを入力してください"
      : /^https?:\/\//i.test(value)
        ? "URLから候補を表示しています"
        : `「${value}」の候補です`;
    renderCandidates();
  }

  document.querySelector("[data-subscribe-search]").addEventListener("click", searchCandidates);
  subscribeInput.addEventListener("input", searchCandidates);
  subscribeInput.addEventListener("keydown", (event) => {
    if (event.key === "Enter") searchCandidates();
  });
  document.querySelector("[data-open-search]").addEventListener("click", () => {
    update({ searchOpen: true });
    setTimeout(() => subscribeInput.focus(), 50);
  });
  document.querySelector("[data-close-search]").addEventListener("click", () => {
    update({ searchOpen: false });
  });
  document.querySelector("[data-search-backdrop]").addEventListener("click", () => {
    update({ searchOpen: false });
  });

  async function init() {
    if (bridge && typeof bridge.getState === "function") {
      try {
        const saved = await bridge.getState(defaults);
        if (saved && typeof saved === "object") {
          state = { ...defaults, ...saved };
          if (state.screen === "activity") state.screen = "library";
          if (state.screen === "explore" || state.screen === "ask") state.screen = "subscribe";
        }
      } catch (_) {
        state = { ...defaults };
      }
    }
    render();
  }

  window.addEventListener("hatch-widget-state", (event) => {
    if (event.detail && event.detail.state) {
      state = { ...defaults, ...event.detail.state };
      if (state.screen === "activity") state.screen = "library";
          if (state.screen === "explore" || state.screen === "ask") state.screen = "subscribe";
      render();
    }
  });

  init();
})();
