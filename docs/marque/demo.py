"""Reconstruit la page de démonstration autonome (lecteur + moteur v2 embarqué + police embarquée).
Usage : python3 demo.py CHEMIN/index.html (la page existante fournit l'en-tête et les styles)."""
import base64, pathlib, re, sys
HERE = pathlib.Path(__file__).parent
dest = pathlib.Path(sys.argv[1]); s = dest.read_text()
font = base64.b64encode((HERE / "fonts/CormorantGaramond-Regular.ttf").read_bytes()).decode()
icon = (HERE / "out/icone-108.svg").read_text()
head = s[:s.index("<main>")]
head = re.sub(r'<link rel="preconnect"[^>]*>(<link[^>]*>)?', '<link rel="preconnect" href="https://fonts.googleapis.com"><link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;600&display=swap" rel="stylesheet">', head)
head = head.replace("</style></head>", f'@font-face{{font-family:"Luzelle Garamond";src:url(data:font/ttf;base64,{font}) format("truetype");font-weight:400}}\n</style></head>', 1)
head = head.replace('--jade:#2ED3A0', '--jade:#D0EC68').replace('--bg:#0A0C0B', '--bg:#05070B')
head = head.replace('h1{font:400 44px/1.05 "Instrument Serif",serif', 'h1{font:400 48px/1.05 "Luzelle Garamond",serif;color:#F6EEC8;letter-spacing:.05em')
head = head.replace('button.on{background:var(--jade);color:#04140d', 'button.on{background:var(--jade);color:#121506')
main = '''<main>
<div class="phone"><canvas id="c" aria-label="Animation d'ouverture de Luzelle"></canvas></div>
<section>
<h1>Luzelle</h1>
<p>L'animation d'ouverture, au même tracé et au même minutage que dans l'appli : la trace d'une luciole en pose longue. Touche l'écran du téléphone ou « Rejouer ». Ralentis pour juger chaque détail, ou fais glisser la barre.</p>
<div class="row"><button id="play" class="on">Rejouer</button><button data-s="1" class="on">Vitesse ×1</button><button data-s="0.5">×0,5</button><button data-s="0.2">×0,2</button><button id="loop">Boucle : non</button></div>
<input id="scrub" type="range" min="0" max="2540" value="0" aria-label="Position dans l'animation"><div id="t">0 ms / 2540 ms</div>
<div class="steps" id="steps"></div>
<div class="logos"><div><canvas id="l1"></canvas><div>Sombre</div></div><div><canvas id="l2"></canvas><div>Clair</div></div><div><div id="l3"></div><div>Icône (48 px)</div></div></div>
</section>
</main>
'''
geom = (HERE / "out/geom.js").read_text(); eng = (HERE / "luciole.js").read_text()
player = r'''<script>
{
const g=L.build(window.G), END=L.T.end, HOLD=900;
const c=document.getElementById('c'), x=c.getContext('2d');
const scrub=document.getElementById('scrub'), tl=document.getElementById('t');
let speed=1, loop=false, t=0, playing=false, last=0;
const steps=[[140,'Le logo du splash s’efface'],[420,'Entrée de la luciole (un éclat)'],[760,'Début du tracé'],[1080,'La bulle (vol naturel, éclats)'],[1420,'Le combiné'],[1700,'Elle se pose'],[1980,'Deux éclats : le mot s’allume'],[2540,'Image finale']];
document.getElementById('steps').innerHTML=steps.map(([ms,n])=>`<button data-t="${ms}">${(ms/1000).toFixed(2).replace('.',',')} s · ${n}</button>`).join('');
function size(){const r=c.getBoundingClientRect(),d=devicePixelRatio||1;c.width=Math.round(r.width*d);c.height=Math.round(r.height*d)}
function draw(tt){L.scene(x,g,c.width,c.height,c.width/411,tt,true);scrub.value=Math.min(tt,END);tl.textContent=`${Math.round(Math.min(tt,END))} ms / ${END} ms`}
function tick(now){if(!playing)return;t+=(now-last)*speed;last=now;
  if(t>=END+HOLD){if(loop)t=0;else{t=END;playing=false;draw(t);return}}
  draw(Math.min(t,END));requestAnimationFrame(tick)}
function play(){t=0;last=performance.now();if(!playing){playing=true;requestAnimationFrame(tick)}}
document.getElementById('play').onclick=play;c.onclick=play;
document.querySelectorAll('[data-s]').forEach(b=>b.onclick=()=>{speed=+b.dataset.s;document.querySelectorAll('[data-s]').forEach(o=>o.classList.toggle('on',o===b))});
const lb=document.getElementById('loop');lb.onclick=()=>{loop=!loop;lb.textContent='Boucle : '+(loop?'oui':'non');lb.classList.toggle('on',loop);if(loop&&!playing)play()};
scrub.oninput=()=>{playing=false;t=+scrub.value;draw(t)};
document.getElementById('steps').onclick=e=>{const b=e.target.closest('[data-t]');if(b){playing=false;t=+b.dataset.t;draw(t)}};
function logo(id,light){const k=document.getElementById(id),d=devicePixelRatio||1,s=k.getBoundingClientRect().width;k.width=Math.round(s*d);k.height=k.width;const y=k.getContext('2d');
  if(light){y.fillStyle='#F6F3EC';y.fillRect(0,0,k.width,k.height)}else{const gr=y.createLinearGradient(0,0,0,k.height);gr.addColorStop(0,L.C.NIGHT0);gr.addColorStop(1,L.C.NIGHT1);y.fillStyle=gr;y.fillRect(0,0,k.width,k.height)}
  y.save();y.scale(k.width/66,k.width/66);y.translate(-21,-21);L.logo(y,g,{light});y.restore()}
const ic=document.getElementById('l3');ic.innerHTML=`<div style="width:100%;aspect-ratio:1;border-radius:22px;background:#0b0f18;display:grid;place-items:center"><div style="width:48px;height:48px;border-radius:50%;overflow:hidden"><div style="width:72px;height:72px;margin:-12px">__ICON__</div></div></div>`;
ic.querySelector('svg').setAttribute('width','72');ic.querySelector('svg').setAttribute('height','72');
const ro=new ResizeObserver(()=>{size();draw(Math.min(t,END));logo('l1',false);logo('l2',true)});ro.observe(c);
document.fonts.load('400 46px "Luzelle Garamond"').finally(()=>{size();play()});
}
</script></body></html>'''.replace("__ICON__", icon.replace("`", ""))
dest.write_text(head + main + f"<script>{geom}</script>\n<script>{eng}</script>\n" + player)
print("ok", dest.stat().st_size)
