(() => {
    // Never pick a player from a recommendation, promoted post or comment.
    const match = location.pathname.match(/\/comments\/([a-z0-9]+)/i);
    if (!match) return null;
    const id = match[1];
    const post = document.querySelector('shreddit-post[id="t3_' + id + '"], shreddit-post[thingid="t3_' + id + '"]');
    if (!post) return null;
    if (post.hasAttribute('removed') || post.hasAttribute('deleted') ||
        post.querySelector('shreddit-post-removed,shreddit-post-unavailable')) return 'unavailable';

    const href = post.getAttribute('content-href') || '';
    const type = post.getAttribute('post-type');
    const sources = href.startsWith('https://v.redd.it/') ? [href] : [];
    const players = post.querySelectorAll('shreddit-player, shreddit-video, video, source');
    for (const player of players) {
        if (player.closest('shreddit-comment,shreddit-ad-post')) continue;
        for (const attr of ['src', 'data-src', 'packaged-media-json', 'playback-url', 'hls-url', 'dash-url']) {
            sources.push(player.getAttribute(attr) || '');
        }
    }
    for (const source of sources) {
        const media = source.replace(/\\\//g, '/').match(/https:\/\/v\.redd\.it\/([a-z0-9_-]+)(?=[/?#"'\s]|$)/i);
        if (media) return 'https://v.redd.it/' + media[1];
    }
    const crosspost = post.querySelector('shreddit-crosspost,shreddit-post, [slot="crosspost"]');
    const link = crosspost && crosspost.querySelector('a[href*="/comments/"]');
    const original = (crosspost && crosspost.getAttribute('permalink')) ||
        (link && link.getAttribute('href')) ||
        post.getAttribute('crosspost-permalink') || href;
    if (original && /\/comments\/[a-z0-9]+/i.test(original)) {
        const url = new URL(original, location.href);
        if (url.pathname.split('/comments/')[1].split('/')[0] !== id) return url.href;
    }
    if ((type === 'link' || type === 'rich:video') && href) return 'external';
    if (type === 'video' || players.length || crosspost) return 'unsupported';
    return 'empty';
})()
