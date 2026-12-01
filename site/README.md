# 紹介サイト (GitHub Pages)

https://aida0710.github.io/minecraft-java-chat-translator/ のソース。`main` の `site/` が変わると `.github/workflows/pages.yml` が Jekyll で組み立てて公開する。

## ページの書き方

ページは `index.md` の 1 枚。画像と動画は `assets/` に置く。先頭の項目 (front matter) の意味:

| 項目 | 内容 |
| --- | --- |
| `title` | mod の名前 |
| `minecraft` / `loaders` | 対応する Minecraft の版とローダー |
| `version` | 公開している最新の版。「ダウンロード」は Release のタグ `chat-translator-v<version>` を開く (無ければ Release の一覧) |
| `icon` | mod のアイコン (正方形。SVG か PNG)。ページの見出しとブラウザのタブに出す |
| `summary.ja` / `summary.en` | 1 文の説明 |
| `video` / `video_poster` | 紹介動画と、再生前に出す画像 (無ければ省く) |
| `demo` | ページの冒頭のチャット欄に流す発言 (無ければ省く)。`ui` はボタンと説明の表記 (ゲーム内と同じ)、`lines.ja` / `lines.en` は届く順の発言。動きは `assets/js/chat-demo.js` |
| `features` | できることの一覧。画像と、日本語・英語の見出しと説明 |

本文 (front matter の後) は `<div data-lang="ja" markdown="1">` と `<div data-lang="en" markdown="1">` に分けて書く。画面の右上の「日本語 / English」で、選んだ方だけが表示される。

## 手元で確かめる

```bash
docker run --rm -v "$PWD/site:/srv" -w /srv -p 4000:4000 ruby:3.3 \
  sh -c "gem install --silent jekyll kramdown-parser-gfm webrick && jekyll serve --host 0.0.0.0"
```

http://localhost:4000/minecraft-java-chat-translator/ で見られる。
