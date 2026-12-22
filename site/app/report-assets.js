// Estilo y código del informe HTML: los mismos que usa la app (ProjectExporter.HTML_CSS y HTML_JS).

export const HTML_CSS = `
:root{--ink:#1B1F27;--mut:#5F6673;--brand:#1F4E8C;--rule:#D5D9E0;--bg:#F3F5F8}
*{box-sizing:border-box}
body{margin:0;font:15px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;color:var(--ink);background:var(--bg)}
.cover{background:var(--brand);color:#fff;padding:32px 20px}
.cover h1{margin:6px 0;font-size:28px}
.kicker{margin:0;font-size:12px;letter-spacing:.08em;color:#BFD3F0;font-weight:700}
.client{margin:0;color:#DDE7F5}
.date{margin:10px 0 0;font-size:13px;color:#BFD3F0}
main{max-width:1100px;margin:0 auto;padding:16px}
.desc{color:var(--mut)}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(120px,1fr));gap:10px;margin:12px 0}
.stats div{background:#fff;border-radius:12px;padding:12px}
.stats b{display:block;font-size:24px;color:var(--brand)}
.stats span{font-size:12px;color:var(--mut)}
.filters{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin:8px 0 16px}
.chip{display:flex;gap:6px;align-items:center;background:#fff;border-radius:20px;padding:6px 12px;font-size:13px;cursor:pointer}
.chip input{display:none}
.chip i{width:10px;height:10px;border-radius:50%;background:var(--c)}
.chip:has(input:not(:checked)){opacity:.45}
nav{background:#fff;border-radius:12px;padding:8px 16px}
nav h2{font-size:16px}
nav ul{padding-left:18px}
nav small{color:var(--mut)}
a{color:var(--brand)}
.doc{margin-top:24px}
.doc h2{margin:24px 0 2px;font-size:20px}
.sub{margin:0 0 10px;color:var(--mut);font-size:13px}
.plan{position:relative;background:#fff;border:1px solid var(--rule);width:100%}
.plan img{width:100%;height:100%;display:block}
.plan svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}
.area{fill:rgba(224,122,31,.2);stroke:#E07A1F;stroke-width:2;vector-effect:non-scaling-stroke}
.len{fill:none;stroke:#E07A1F;stroke-width:2;vector-effect:non-scaling-stroke}
.mlabel{position:absolute;transform:translate(-50%,-50%);background:#E07A1F;color:#fff;font-size:11px;font-weight:700;padding:1px 6px;border-radius:6px;white-space:nowrap}
.pin{position:absolute;transform:translate(-50%,-50%);width:24px;height:24px;border-radius:50%;background:var(--c);border:2px solid #fff;color:#fff;font:700 11px/20px system-ui;text-align:center;text-decoration:none;box-shadow:0 1px 3px rgba(0,0,0,.35)}
.obs{background:#fff;border-radius:14px;padding:14px 16px;margin:14px 0;border-left:5px solid var(--c);scroll-margin-top:12px}
.obs:target{box-shadow:0 0 0 3px var(--c)}
.head{display:flex;gap:10px;align-items:center}
.head h3{margin:0;font-size:17px;flex:1}
.head .num{width:28px;height:28px;border-radius:50%;background:var(--c);color:#fff;font-weight:700;display:grid;place-items:center;flex:none}
.badge{background:var(--c);color:#fff;font-size:12px;font-weight:700;padding:3px 10px;border-radius:10px}
.meta{color:var(--mut);font-size:13px;margin:6px 0}
.note{white-space:pre-wrap;margin:6px 0}
dl{display:grid;grid-template-columns:max-content 1fr;gap:2px 12px;font-size:14px;margin:6px 0}
dt{color:var(--mut)}
dd{margin:0}
.row{display:grid;grid-template-columns:minmax(0,2fr) minmax(0,3fr);gap:14px;margin-top:10px;align-items:start}
figure{margin:0 0 10px}
figure img{width:100%;border-radius:8px;display:block;cursor:zoom-in}
figcaption{font-size:12px;color:var(--mut);margin-top:3px}
.tbl{overflow-x:auto;background:#fff;border-radius:12px}
table{border-collapse:collapse;width:100%;font-size:14px}
th{background:var(--brand);color:#fff;text-align:left;padding:8px}
td{padding:7px 8px;border-top:1px solid var(--rule)}
.num{text-align:right}
td.num{font-weight:700}
.blk{border-left:4px solid var(--b);background:var(--t);border-radius:0 10px 10px 0;padding:8px 12px;margin:10px 0}
.blk h4{margin:0 0 2px;font-size:12px;letter-spacing:.06em;text-transform:uppercase;color:var(--b)}
.blk .note{margin:2px 0}
.ask{--b:#C0392B;--t:#FDF1F0}
.fix{--b:#23824A;--t:#EFF8F2}
.wait{--b:#7A808C;--t:#F4F5F7}
.thumbs{display:flex;flex-wrap:wrap;gap:6px;margin-top:6px}
.thumbs img{width:120px;height:90px;object-fit:cover;border-radius:6px;cursor:zoom-in}
.files{font-size:13px;margin:6px 0 0}
.hist{margin:8px 0;font-size:14px}
.hist summary{cursor:pointer;color:var(--brand);font-weight:600}
.hist ul{margin:6px 0;padding-left:18px}
.hist li{margin:2px 0}
.pin.rfi{border-radius:5px}
.obs.rfi .num{border-radius:6px}
.qa h4{margin:10px 0 2px;font-size:12px;letter-spacing:.06em;text-transform:uppercase;color:var(--brand)}
.pending{margin:4px 0;color:#D93F3F;font-style:italic}
td.late{color:#D93F3F;font-weight:700}
td .badge{background:var(--c);white-space:nowrap}
footer{text-align:center;color:var(--mut);font-size:12px;padding:24px}
#lb{position:fixed;inset:0;background:rgba(0,0,0,.92);overflow:auto;z-index:9;cursor:zoom-out}
#lb img{display:block;min-width:100%;max-width:none}
.hide{display:none!important}
@media(max-width:640px){.stats{grid-template-columns:repeat(2,1fr)}
.row{grid-template-columns:1fr}
.pin{width:20px;height:20px;font-size:10px;line-height:16px}}
@media print{.filters,nav,#lb{display:none}
.obs{break-inside:avoid}}
@page{size:A4;margin:12mm}
`;

export const HTML_JS = `
document.querySelectorAll('.filters input').forEach(function(c){c.onchange=function(){document.querySelectorAll('[data-s="'+c.dataset.s+'"]').forEach(function(e){if(e!==c)e.classList.toggle('hide',!c.checked)})}});
var lb=document.getElementById('lb'),li=lb.querySelector('img');document.querySelectorAll('img.zoom').forEach(function(i){i.onclick=function(){li.src=i.src;li.style.width=i.closest('.plan')?'250%':'100%';lb.hidden=false}});lb.onclick=function(){lb.hidden=true;li.src=''};
`;
