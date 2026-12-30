// 从仓库根目录的 index.html 生成安卓用的网页资源。
// 用法：node tools/build-web.mjs [网页文件]
import {mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync} from 'node:fs';
import {dirname, join, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const tools = dirname(fileURLToPath(import.meta.url));
const source = process.argv[2] || resolve(tools, '../../index.html');
const main = resolve(tools, '../app/src/main');
const web = join(main, 'assets/web');
let html = readFileSync(source, 'utf8').replace(/\r\n/g, '\n');

const start = html.indexOf('const daymarkEdition=');
const end = html.indexOf(';\n', start);
if (start < 0 || end < 0) throw Error('找不到 daymarkEdition，页面格式变了');
const edition = JSON.parse(html.slice(start + 'const daymarkEdition='.length, end));

mkdirSync(web, {recursive: true});
for (const name of readdirSync(web)) rmSync(join(web, name), {recursive: true, force: true});
// 图片和音频拆成独立文件，启动时不必解析；文字识别组件保持内嵌。
let files = 0;
for (const [path, url] of Object.entries(edition.assets)) {
  if (!/^(creatures|audio)\/[\w.-]+$/.test(path)) continue;
  const match = /^data:[^,]*;base64,(.*)$/s.exec(url);
  delete edition.assets[path];
  if (!match) {
    // 旧版 mp3 只剩外部引用，页面已改用 m4a。
    if (path.endsWith('.mp3') && !html.includes("+'.mp3'")) continue;
    throw Error('无法解码 ' + path);
  }
  mkdirSync(dirname(join(web, path)), {recursive: true});
  writeFileSync(join(web, path), Buffer.from(match[1], 'base64'));
  files++;
}
edition.id = 'android';
edition.android = true;
html = html.slice(0, start) + 'const daymarkEdition=' + JSON.stringify(edition) + html.slice(end);

// WebView 没有系统分享，屏幕常亮也不可靠，改走原生。
const shim = `<style>
/* 手机横屏：侧栏比屏幕高，要能滚动到最后几项。 */
@media(min-width:681px) and (max-height:640px){html .rail{height:100dvh;max-height:100dvh;overflow-y:auto;overscroll-behavior:contain}}
/* 小屏配大字号时，底部导航不折行。 */
@media(max-width:680px){html .rail .nav-link{white-space:nowrap;font-size:min(.69rem,3.8vw)}}
</style><script>
Object.defineProperty(navigator,'share',{value:async({text='',url=''}={})=>DaymarkAndroid.shareText([text,url].filter(Boolean).join('\\n'))});
Object.defineProperty(navigator,'wakeLock',{value:{request:async()=>{
  DaymarkAndroid.keepAwake(true);
  return {released:false,async release(){this.released=true;DaymarkAndroid.keepAwake(false);}};
}}});
// WebView 不支持 blob 下载，交给系统的“保存到”界面。
{
  const save=async link=>{
    try{
      const blob=await (await fetch(link.href)).blob();
      const reader=new FileReader();
      reader.onload=()=>DaymarkAndroid.saveFile(link.download||'日迹',blob.type||'application/octet-stream',reader.result.split(',')[1]||'');
      reader.readAsDataURL(blob);
    }catch{notify('无法保存文件，请重试。');}
  };
  const isBlob=link=>link?.hasAttribute('download')&&link.href.startsWith('blob:');
  const click=HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click=function(){if(isBlob(this)&&!this.isConnected) save(this);else click.call(this);};
  window.addEventListener('click',event=>{
    const link=event.target.closest?.('a[download]');
    if(event.defaultPrevented||!isBlob(link)) return;
    event.preventDefault();save(link);
  });
}
</script>`;
const swap = (from, to) => {
  if (html.split(from).length !== 2) throw Error('页面文字变了，请检查：' + from);
  html = html.replace(from, () => to);
};
swap('<h2>日迹设计：Caddie</h2></div><div class="settings">',
  '<h2>关于日迹</h2></div><div class="settings"><p>应用开发：Caddie<br>安卓版开发：蒲公英</p>');
swap('<p>记录保存在当前浏览器。换设备时可导出备份', '<p>记录只保存在这台手机里，卸载应用会一并删除。换设备或卸载前请先导出备份');
html = html.replace(/<link rel="manifest"[^>]*>/, '').replace('</head>', () => shim + '</head>');
writeFileSync(join(web, 'index.html'), html);
console.log(`完成：${files} 个素材文件，页面 ${(html.length / 1e6).toFixed(1)} MB，剩余内嵌：${Object.keys(edition.assets).join(', ')}`);
