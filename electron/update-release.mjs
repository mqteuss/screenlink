// Only stable, three-part release tags are published by ScreenLink.
function parts(input) {
  const match = /^v?(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$/i.exec(String(input ?? '').trim());
  const numbers = match?.slice(1).map(Number);
  return numbers?.every(Number.isSafeInteger) ? numbers : null;
}

export function portableUpdateState(currentVersion, release) {
  const installed = parts(currentVersion);
  const published = parts(release?.tag_name);
  if (!installed || !published || release.draft || release.prerelease) throw new Error('Publicação inválida.');
  const firstDifference = published.findIndex((n, index) => n !== installed[index]);
  if (firstDifference < 0 || published[firstDifference] < installed[firstDifference]) {
    return { status: 'current', version: '', message: 'Seu ScreenLink está atualizado. Nenhum download necessário.' };
  }
  const version = published.join('.');
  const expected = 'https://github.com/mqteuss/screenlink/releases/download/v' + version + '/ScreenLink-Portable-x64.exe';
  if (!Array.isArray(release.assets) || !release.assets.some(asset =>
    asset?.name === 'ScreenLink-Portable-x64.exe' && asset.browser_download_url === expected && asset.size > 0
  )) throw new Error('A edição portátil desta versão ainda não está disponível.');
  return { status: 'available', version, message: 'Há uma versão mais recente da edição portátil.' };
}
