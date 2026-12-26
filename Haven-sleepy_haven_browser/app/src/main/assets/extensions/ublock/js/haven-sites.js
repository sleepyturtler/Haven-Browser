/* Added by Haven (not part of uBlock Origin): the app's per-site switches become trusted sites. */
import './ublock.js';
import µb from './background.js';

async function apply(sites) {
    await µb.isReadyPromise;
    const { havenTrusted = [] } = await browser.storage.local.get('havenTrusted');
    // Only what Haven added is ever removed, so the reader's own list stays.
    const added = new Set(havenTrusted);
    for ( const site of sites ) {
        const url = `https://${site}/`;
        if ( µb.isTrustedSite(url) ) { continue; }
        µb.toggleTrustedStatus(url, '', true);
        added.add(site);
    }
    for ( const site of [ ...added ] ) {
        if ( sites.includes(site) ) { continue; }
        µb.toggleTrustedStatus(`https://${site}/`, '', false);
        added.delete(site);
    }
    await browser.storage.local.set({ havenTrusted: [ ...added ] });
}

let queue = Promise.resolve();

// The app may attach after this page starts, so a refused port is tried again.
function connect() {
    const port = browser.runtime.connectNative('havenSites');
    port.onMessage.addListener(({ sites }) => {
        queue = queue.then(() => apply(sites)).catch(console.error);
    });
    port.onDisconnect.addListener(() => setTimeout(connect, 2000));
}

connect();
