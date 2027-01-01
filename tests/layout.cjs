const fs=require('node:fs'),{execFileSync}=require('node:child_process'),path=require('node:path')
const html=fs.readFileSync('app/src/main/assets/index.html','utf8')
const dir=fs.mkdtempSync(path.resolve('layout-'))
const page=path.join(dir,'check.html')
const sample=`<script>
window.AndroidWifi={
 read:()=>JSON.stringify({ssid:'SIM DIGITAL - REDE CORPORATIVA DE TESTE',freq:5180,speed:540,rssi:-55}),
 scan:()=>JSON.stringify({started:false}),scanResults:()=>'[]'
}
</script>`
const check=`<script>
function verify(){
 const issues=[]
 if(!document.getElementById('scan6')||!document.getElementById('startSpeedTest'))issues.push('recursos')
 window.Campo={visits:()=>JSON.stringify(window.records||[]),saveVisit:raw=>{window.records=[JSON.parse(raw)];return 'ok'},visit:()=>JSON.stringify(window.records[0])}
 const el=id=>document.getElementById(id)
 if(document.querySelector('[data-m="ponto"],[data-m="rot"],[data-m="comodo"]')||!document.querySelector('#gpsStart'))issues.push('modos')
 for(const w of [320,360,412,768]){
  document.body.style.width=w+'px'
  const checkWidth=el=>{if(el.scrollWidth>el.clientWidth+2)issues.push([w,el.id||el.tagName,el.scrollWidth,el.clientWidth])}
  const guide=document.querySelector('#guia')
  guide.style.width=w+'px';guide.hidden=false;checkWidth(guide)
  document.querySelector('#ok').click()
  for(const tab of document.querySelectorAll('nav button')){
   tab.click()
   const view=document.getElementById(tab.dataset.t)
   if(view.id==='tmapa'){
    const sw=document.querySelector('#camSwitch');
    if(!sw||!sw.clientWidth||sw.getBoundingClientRect().left<document.querySelector('#vivo').getBoundingClientRect().right)issues.push('camera');
   }
   if(view.hidden||view.clientHeight<1)issues.push('nav '+tab.dataset.t)
   for(const el of [view,...document.querySelectorAll('header,nav,nav button,.card,#modos,.painel,#gpsStart,.pe')]){
    if(el.clientWidth)checkWidth(el)
   }
   if(view.id==='tmapa'&&(!document.querySelector('#gpsStart').clientWidth||!document.querySelector('#c').clientHeight))issues.push('map')
  }
 }
 el('cliente').value='Cliente de teste';el('os').value='123'
 registrarAmostra('inicio',500,600);registrarAmostra('sensor',510,605);
 el('salvarVisita').click()
 if(!window.records?.[0]?.map.startsWith('data:image/jpeg')||!el('historico').querySelector('button'))issues.push('visita')
 else{el('historico').querySelector('button').click();if(!el('historico').querySelector('img'))issues.push('prévia')}
 document.body.textContent=issues.length?'PROBLEMA'+JSON.stringify(issues):'VERIFICADO'
}
verify()
</script>`
fs.writeFileSync(page,html.replace('<script>',sample+'<script>').replace('</body>',check+'</body>'))
const out=execFileSync('google-chrome',['--headless','--disable-gpu','--disable-background-networking','--user-data-dir='+dir+'/profile','--window-size=820,800','--dump-dom','file://'+page],{encoding:'utf8',timeout:30000})
if(!/>VERIFICADO\s*<\/body>/.test(out))throw Error(out.slice(-600))
console.log('Navegação e larguras verificadas')
