from pathlib import Path
from html import escape
OUT=Path(__file__).parent
W,H=1440,810
colors={'space':('#142b4b','#070c18','#7599cb'),'snow':('#537984','#102432','#adcdce'),'city':('#694452','#171b30','#da9a7f'),'sea':('#3e7d86','#102b3c','#b2d4d7'),'sun':('#8c6451','#242236','#deb17d')}
def txt(x,y,text,size=20,color='#f4f5f8',weight=400,extra=''):
 return f'<text x="{x}" y="{y}" fill="{color}" font-family="Inter, sans-serif" font-size="{size}" font-weight="{weight}" {extra}>{escape(str(text))}</text>'
def art(kind,x,y,w,h,opacity=1):
 name={'space':'orbita','snow':'nord','city':'soglia','sea':'mare','sun':'luce'}[kind]
 if w>700:
  x=0;w=1440
  content=f'<image href="artworks/{name}.png" x="0" y="{-85 if h<500 else -30}" width="1440" height="810" preserveAspectRatio="xMidYMid slice"/>'
 else:
  content=f'<image href="artworks/{name}.png" x="0" y="0" width="{w}" height="{h}" preserveAspectRatio="xMidYMid slice"/>'
 return f'<svg x="{x}" y="{y}" width="{w}" height="{h}" viewBox="0 0 {w} {h}" overflow="hidden" opacity="{opacity}">{content}<rect width="{w}" height="{h}" fill="#07101a" opacity=".07"/></svg>'
def start(title,active='Home'):
 global parts
 parts=[f'<svg xmlns="http://www.w3.org/2000/svg" width="1440" height="810" viewBox="0 0 1440 810" role="img"><title>{escape(title)}</title><defs><linearGradient id="heroShade"><stop stop-color="#090d14"/><stop offset=".48" stop-color="#090d14" stop-opacity=".87"/><stop offset="1" stop-color="#090d14" stop-opacity=".05"/></linearGradient><linearGradient id="bottomShade" x2="0" y2="1"><stop stop-color="#090d14" stop-opacity="0"/><stop offset="1" stop-color="#090d14"/></linearGradient></defs><rect width="1440" height="810" fill="#090d14"/>']
def nav(active):
 parts.extend([txt(64,49,'JELLYFIN',17,'#e3e7ee',700, 'letter-spacing="3"'),txt(182,49,'LITE',11,'#8ba3bb',600,'letter-spacing="2"')])
 for x,label in [(515,'Home'),(615,'Film'),(700,'Serie TV'),(835,'Cerca')]:
  if label==active: parts.append(f'<rect x="{x-18}" y="21" width="{115 if label=="Serie TV" else 90}" height="44" rx="22" fill="#ffffff" fill-opacity=".15"/>')
  parts.append(txt(x,50,label,19,'#fff' if label==active else '#b6becb',600 if label==active else 400))
 parts.extend(['<g transform="translate(1235 42)" stroke="#c7ced9" stroke-width="2" fill="none"><circle r="10"/><circle r="4"/><path d="M0-15V-10M0 10V15M-15 0H-10M10 0H15M-11-11L-7-7M7 7L11 11M-11 11L-7 7M7-7L11-11"/></g>','<circle cx="1336" cy="42" r="20" fill="#2a3545"/>',txt(1329,49,'J',17,'#d9e3ed',600)])
def card(x,y,title,sub,kind,focus=False,progress=None,w=288):
 h=w*9/16
 parts.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="11" fill="#1d2837"/>')
 uid=f'clip{x}{y}'
 parts.append(f'<clipPath id="{uid}"><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="11"/></clipPath><g clip-path="url(#{uid})">{art(kind,x,y,w,h)}</g>')
 if progress is not None:
  parts.append(f'<rect x="{x+10}" y="{y+h-9}" width="{w-20}" height="3" rx="1" fill="#ffffff" fill-opacity=".25"/><rect x="{x+10}" y="{y+h-9}" width="{(w-20)*progress}" height="3" rx="1" fill="#f2f5fa"/>')
 if focus: parts.append(f'<rect x="{x-4}" y="{y-4}" width="{w+8}" height="{h+8}" rx="14" stroke="#f9fbff" stroke-width="3" fill="none"/>')
 parts.append(txt(x,y+h+30,title,19,'#f1f3f8',600))
 parts.append(txt(x,y+h+55,sub,15,'#99a5b6'))
def button(x,y,w,label,focus=False):
 parts.append(f'<rect x="{x}" y="{y}" width="{w}" height="48" rx="8" fill="{"#f5f7fb" if focus else "#222b38"}"/>')
 parts.append(txt(x+w/2,y+31,label,18,'#111722' if focus else '#e4e9f1',600,'text-anchor="middle"'))
 if focus: parts.append(f'<rect x="{x-4}" y="{y-4}" width="{w+8}" height="56" rx="11" fill="none" stroke="#f5f7fb" stroke-width="2" opacity=".7"/>')
def save(name):
 parts.append('</svg>'); (OUT/f'{name}.svg').write_text(''.join(parts))
start('Home moderna — In visione')
parts+=[art('snow',560,0,880,445),'<rect width="1440" height="445" fill="url(#heroShade)"/><rect y="290" width="1440" height="160" fill="url(#bottomShade)"/>']; nav('Home')
parts += [txt(66,140,'SERIE TV · STAGIONE 1',12,'#b1bdcf',600,'letter-spacing="2.5"'),txt(62,222,'NORD',76,'#fff',700,'letter-spacing="4"'),txt(65,264,'2025  ·  Drammatico  ·  2 stagioni',17,'#b4becd'),txt(65,307,'Una scomparsa. Una città che nasconde troppo.',21,'#d9dfe8'),txt(65,344,'S1 E3 · La notte lunga  /  Ancora 28 min',16,'#a4b1c2'),txt(64,417,'In visione',27,'#f5f7fb',650),txt(1370,415,'Serie TV, poi film',14,'#8190a4',400,'text-anchor="end"')]
for i,(t,sub,k,p) in enumerate([('Nord','S1 E3 · Ancora 28 min','snow',.36),('La soglia','S2 E1 · Prossimo episodio','city',None),('Mare aperto','S1 E6 · Ancora 12 min','sea',.72),('Orbita','Film · Ancora 1 h 19 min','space',.28),('L’ultima luce','Film · Ancora 54 min','sun',.4)]): card(64+i*306,442,t,sub,k,i==0,p)
parts.append(txt(64,714,'Aggiunti di recente',26,'#f5f7fb',650))
for i,k in enumerate(['space','sun','city','snow','sea']): card(64+i*306,738,'','',k)
save('01-home')
start('Dettaglio moderno — Orbita')
parts += [art('space',460,0,980,590),'<rect width="1440" height="590" fill="url(#heroShade)"/><rect y="360" width="1440" height="240" fill="url(#bottomShade)"/>']; nav('')
parts += [txt(64,122,'‹  Indietro',17,'#9eacbd'),txt(64,206,'ORBITA',72,'#fff',700,'letter-spacing="4"'),txt(66,252,'2025  ·  1 h 52 min  ·  Fantascienza',18,'#b4bfce'),txt(66,303,'Ai margini del sistema solare, un segnale riapre',21,'#dde3ed'),txt(66,334,'una missione che tutti credevano conclusa.',21,'#dde3ed'),txt(66,380,'1080p · Audio italiano · Sottotitoli disponibili',14,'#98a9be')]
button(68,418,238,'▶  Riprendi da 32:18',True);button(324,418,174,'Dall’inizio');button(516,418,52,'♡');button(586,418,168,'✓  Segna visto')
parts += ['<rect x="68" y="490" width="430" height="3" rx="1" fill="#ffffff" fill-opacity=".16"/><rect x="68" y="490" width="124" height="3" rx="1" fill="#d5e0ed"/>',txt(68,521,'Ancora 1 h 19 min',15,'#9dacc0'),txt(64,588,'Altre storie da scoprire',26,'#f5f7fb',650)]
for i,(t,k) in enumerate([('Oltre l’orbita','space'),('L’ultima luce','sun'),('La soglia','city'),('Mare aperto','sea'),('Nord','snow')]): card(64+i*264,615,t,'',k,w=246)
save('02-dettaglio')
start('Ricerca moderna — risultati e tastiera');nav('Cerca')
parts += [txt(64,126,'Cerca',38,'#f8f9fc',650),'<rect x="64" y="155" width="400" height="58" rx="11" fill="#181f2b"/>',txt(84,193,'orb',24),'<path d="M131 171V198" stroke="#fff" stroke-width="2"/>',txt(66,253,'Inserisci un titolo',15,'#8f9eb2')]
keys='ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'
for i,ch in enumerate(keys):
 x=64+(i%6)*66;y=278+(i//6)*57;focus=ch=='B'; parts.append(f'<rect x="{x}" y="{y}" width="54" height="45" rx="7" fill="{"#edf3fc" if focus else "#171e29"}"/>'); parts.append(txt(x+27,y+30,ch,21,'#111b29' if focus else '#c8d1df',500,'text-anchor="middle"'))
button(64,638,186,'Spazio');button(268,638,186,'⌫  Cancella')
parts += [txt(532,188,'Risultati per “orb”',26,'#f5f7fb',650),txt(532,227,'3 risultati  ·  Film e serie TV',16,'#91a0b5')]
for x,y,t,sub,k in [(532,268,'Orbita','Film · 2025','space'),(928,268,'Oltre l’orbita','Serie TV · 2 stagioni','city'),(532,548,'Orbite lontane','Film · 2024','sun')]: card(x,y,t,sub,k,w=348)
save('03-ricerca')
start('Libreria moderna — Film');nav('Film')
parts += [txt(64,139,'Film',40,'#f5f7fb',650),txt(64,174,'128 titoli nella tua libreria',17,'#91a1b7')]
button(1000,113,160,'Generi  ▾');button(1178,113,198,'Titolo: A–Z  ▾')
for i,(t,k) in enumerate([('A nord del mondo','snow'),('Blue Harbor','sea'),('Città di vetro','city'),('L’ultima luce','sun'),('Mare aperto','sea'),('Notte di confine','city'),('Orbita','space'),('Verso casa','snow')]):
 x=64+(i%4)*336;y=221+(i//4)*272;card(x,y,t,'2025' if i%2 else '2024',k,i==0,w=306)
parts += [txt(64,782,'↑↓ Sfoglia  ·  OK Apri dettaglio  ·  Indietro Home',14,'#7f90a6'),txt(1376,782,'1–8 / 128',14,'#7f90a6',400,'text-anchor="end"')]
save('04-libreria')

start('Dettaglio serie — Nord, stagioni ed episodi')
parts += [art('snow',560,0,880,445),'<rect width="1440" height="445" fill="url(#heroShade)"/><rect y="290" width="1440" height="170" fill="url(#bottomShade)"/>']; nav('')
parts += [txt(64,120,'‹  Indietro',17,'#9eacbd'),txt(62,202,'NORD',70,'#fff',700,'letter-spacing="4"'),txt(66,245,'Serie TV · 2025 · 2 stagioni · Drammatico',18,'#b4bfce'),txt(66,288,'Una scomparsa. Una città che nasconde troppo.',21,'#dde3ed')]
button(68,326,268,'▶  Riprendi S1 E3',True);button(354,326,52,'♡')
parts += [txt(64,451,'Episodi',27,'#f5f7fb',650)]
button(1130,419,246,'Stagione 1  ▾')
for i,(t,sub,k,p) in enumerate([('1. La scomparsa','48 min · Visto','city',None),('2. Sotto il ghiaccio','46 min · Visto','snow',None),('3. La notte lunga','52 min · Ancora 28 min','snow',.46),('4. Il confine','49 min','sea',None)]): card(64+i*306,483,t,sub,k,False,p)
parts += [txt(64,764,'Cast e troupe',25,'#f5f7fb',650)]
save('02b-serie')
