const html=require("fs").readFileSync("app/src/main/assets/index.html","utf8");
if(html.includes('id="alinhar"')||html.includes('id="retorno"')||html.includes('passoGuiado'))throw Error('Retorno guiado presente');
const run=new Function(`const navigator={mediaDevices:{}};let clock=100000,Date={now:()=>clock},els={},noop=()=>{},ctx=new Proxy({createRadialGradient:()=>({addColorStop:noop})},{get:(o,k)=>o[k]||noop}),saved;
function el(){return {style:{},dataset:{},children:[],addEventListener:noop,setAttribute:noop,append:noop,getContext:()=>ctx,clientWidth:350,clientHeight:450,hidden:true,value:'',blur:noop,getBoundingClientRect:()=>({left:0,top:0}),setPointerCapture:noop}}
let document={addEventListener:noop,getElementById:id=>els[id]??=el(),querySelectorAll:()=>[],createElement:el},window={},devicePixelRatio=1,addEventListener=noop,setInterval=noop,clearTimeout=noop,localStorage={getItem:()=>null,setItem:(k,v)=>saved=v};
let net={rssi:-60,ssid:'A',freq:5180,bssid:'aa:bb:cc:dd:ee:ff'},AndroidWifi=window.AndroidWifi={read:()=>JSON.stringify(net),startMotionTracking:()=>'heading=1;steps=1',startTracking:()=>'iniciado',stopTracking:noop,stopMotionTracking:noop,stopArTracking:noop};
`+html.split("<script>")[1].split("</script>")[0]+`
return (async()=>{let n=0;
function check(v){if(!v)throw Error('test '+(n+1));
n++}
check(atual===-60&&$('banda').textContent==='5 GHz');
check(canalDaFreq(2412)===1&&canalDaFreq(2484)===14&&canalDaFreq(5180)===36&&canalDaFreq(5825)===165);

check(!conectadoA(net,{...net,frequency:2412})&&conectadoA(net,{...net,frequency:5180}));

leiturasCanais[5]=[{...net,frequency:5180}];
renderCanais(5);
check($('chart5').innerHTML.includes('<rect'));

for(let i=0;
i<200;
i++){clock+=350;
atualizar()}check(hist.length===172);

const inicioTeste=clock;
$('gpsStart').onclick();
check(pts.length===1&&gpsPath[0].source==='inicio'&&pts[0].v===-60);
check(gpsPath[0].t===inicioTeste&&sensorStepCount===0&&fusao.dist===0);
window.onMotionSensor(0,0,true,true);
window.onMotionSensor(null,1,false,false);
check(pts.length===2&&visualPos.y<600);

clock+=6000;
vigiar();
check(emGps);

function fix(lat,acc=3){window.onGpsFix(lat,0,acc,0,0,false,0,0,0,false,'gps')}
fix(1,90);
check(gpsPath.length===2);
const pos=JSON.stringify(visualPos);
for(let i=0;i<60;i++){clock+=1000;fix(1+i*.00001)}
check(JSON.stringify(visualPos)===pos&&gpsPath.length===2);
function gps(lat,v=1.2,err=.2){clock+=1000;atualizar();window.onGpsFix(lat,0,3,v,0,true,err,0,0,false,'gps')}
gps(1);gps(1.00001);gps(1.00002);
check(gpsPath.length===3&&pts.length===3);

window.onMotionSensor(1,0,true,true);
window.onMotionSensor(null,1,false,false);
check(!emGps&&pts.length===4);

$('gpsStop').onclick();
check(JSON.parse(saved).pts.length===4);
$('gpsStart').onclick();
check(pts.length===5);

net.rssi=-127;
atualizar();
check(atual===null);
$('novo').onclick();
$('novo').onclick();
check(!gpsActive&&!gpsPath.length&&!pts.length);

net.rssi=-55;
atualizar();
escolher('ponto');
const tap=(x,y)=>({clientX:x,clientY:y});
$('c').onpointerdown(tap(150,150));
$('c').onpointerup(tap(150,150));
clock+=4900;
coletar();
check(!pts.length);
clock+=200;
coletar();
check(pts.length===1);
resumo();
$('filtro').value='2,4 GHz';
check(filtrados().length===0);
$('filtro').value='5 GHz';
check(filtrados().length===1);
escolher('comodo');
$('c').onpointerdown(tap(120,120));
$('c').onpointerup(tap(220,220));
salvar();
check(comodos.length===1);
resumo();
AndroidWifi.scan=()=>JSON.stringify({started:false,reason:'Cache'});

AndroidWifi.scanResults=()=>JSON.stringify([{...net,frequency:2412,bssid:'aa:bb:cc:dd:ee:fe',channelWidthMhz:20},{...net,frequency:5180,channelWidthMhz:80,centerFreq0:5210},{...net,frequency:5955},{...net,frequency:2437,rssi:-127}]);

await buscarCanais(24);
check(leiturasCanais[24].length===1&&!$('list24').innerHTML.includes('CONECTADO'));

await buscarCanais(5);
check(leiturasCanais[5].length===1&&$('list5').innerHTML.includes('CONECTADO'));

AndroidWifi.scanResults=()=>'null';
await buscarCanais(5);
check(!leiturasCanais[5].length&&$('scanstatus5').textContent.includes('permissões'));

AndroidWifi.startMotionTracking=()=>'';
AndroidWifi.startTracking=()=>'';
$('gpsStart').onclick();
check(emGps&&gpsActive);

AndroidWifi.startTracking=()=>'iniciado';
clock+=16000;
vigiar();
check(gpsApoioOn);
fix(0);
check(gpsPath.length===1);
gps(0);gps(.00001);gps(.00002);
check(gpsPath.length===2);
const repouso=JSON.stringify(visualPos);
for(let i=0;i<60;i++)gps(.00002+i*.00001,.7,.8);
check(JSON.stringify(visualPos)===repouso&&gpsPath.length===2);
$('gpsStop').onclick();
AndroidWifi.startMotionTracking=()=>'heading=1;steps=1';
$('gpsStart').onclick();
const heading=()=>window.onMotionSensor(0,0,true,true);
const pico=()=>window.onMotionSensor(null,1,false,false,true);
heading();pico();
check(gpsPath.length===3);
clock+=500;heading();pico();
check(gpsPath.length===5);
const parado=JSON.stringify(visualPos);
for(let i=0;i<90;i++){heading();gps(1+i*.00001);vigiar()}
check(gpsPath.length===5&&JSON.stringify(visualPos)===parado&&!emGps);
heading();pico();clock+=2000;heading();pico();
check(gpsPath.length===5);
clock+=550;heading();pico();
check(gpsPath.length===7);
$('gpsStop').onclick();
let starts=0,stops=0;
AndroidWifi.startTracking=()=>{starts++;return 'iniciado'};
AndroidWifi.stopTracking=()=>{stops++};
AndroidWifi.startMotionTracking=()=>'heading=1;steps=1;accel=1';
$('gpsStart').onclick();
check(starts===0&&!emGps);
const pulse=()=>{window.onAccelPulse();heading();vigiar()};
for(let i=0;i<20;i++){clock+=800;pulse()}
check(starts===0&&gpsPath.length===8);
for(let i=0;i<8;i++){clock+=600;pulse();pico()}
check(gpsPath.length===16);
clock+=400;window.onMotionSensor(null,1,false,false);
check(gpsPath.length===16);
for(let i=0;i<20;i++){clock+=700;pulse()}
check(gpsPath.length===16&&!emGps);
clock+=6000;heading();vigiar();check(starts===1&&emGps);
pulse();check(!emGps&&stops===1);
net.rssi=-127;atualizar();
clock+=2000;pulse();pico();clock+=600;pulse();pico();
check(gpsPath.length===18&&gpsPath[17].v==null);
$('gpsStop').onclick();
net.rssi=-53;
$('gpsStart').onclick();
check(gpsPath.at(-1).v===-53&&sensorStepCount===0);
const antes=gpsPath.length;
window.onMotionSensor(null,1,false,false,true,true);
clock+=50;heading();
check(gpsPath.length===antes+1&&sensorStepCount===1);
clock+=100;window.onMotionSensor(null,1,false,false);
check(gpsPath.length===antes+1);
for(let i=0;i<20;i++){clock+=600;pulse()}
check(gpsPath.length===antes+1&&!emGps);
window.onMotionSensor(null,1,false,false,true,true);
check(gpsPath.length===antes+2);
let pontos=0,calorVisivel=0,linha=0,seta=0;
ctx.arc=(x,y,r)=>{if(r<20)pontos++;else calorVisivel++};
ctx.stroke=()=>{if(ctx.lineWidth===16)linha++};
ctx.moveTo=(x,y)=>{if(x===0&&y===-22)seta++};
draw();
check(pontos===0);
check(calorVisivel>0&&linha>0&&seta===1);
const total=gpsPath.length;
$('gpsStop').onclick();
calorVisivel=0;linha=0;seta=0;draw();
check(calorVisivel>0&&linha>0&&seta===0&&gpsPath.length===total);
$('passoCm').value='70';
const pi=Math.PI;
function andar(h,ms){
 clock+=ms;atualizar();window.onAccelPulse();window.onMotionSensor(h,0,true,true);
 window.onMotionSensor(null,1,false,false,true,true)
}
function reiniciar(){
 $('gpsStop').onclick();$('novo').onclick();$('novo').onclick();$('gpsStart').onclick();
}
reiniciar();
for(let i=0;i<10;i++)andar(0,450);
check(Math.abs(fusao.dist-7)<.001);
for(let i=0;i<10;i++)andar(pi,850);
check(Math.hypot(visualPos.x-500,visualPos.y-600)<.01);
check(sensorStepCount===20&&Math.abs(fusao.dist-14)<.001);
reiniciar();
for(let i=0;i<6;i++)andar(0,550);
for(let i=0;i<4;i++)andar(pi/2,550);
for(let i=0;i<4;i++)andar(-pi/2,750);
for(let i=0;i<6;i++)andar(pi,800);
check(Math.hypot(visualPos.x-500,visualPos.y-600)<.01);
reiniciar();
for(let i=0;i<6;i++)andar(0,500);
andar(pi/2,500);andar(pi/2,500);
for(let i=0;i<6;i++)andar(pi,500);
check(Math.abs(visualPos.x-500-1.4*GPS_MAP_SCALE)<.001);
reiniciar();
andar(0,500);andar(0,500);andar(pi+.45,500);
check(visualPos.x<500);
for(const lado of [-1,1]){
 reiniciar();
 let x=500,y=600;
 const passos=[...Array(8).fill(0),.62,1.26,1.88,2.51,...Array(8).fill(pi-.12)];
 for(const a of passos){
  const antes=JSON.stringify(gpsPath);
  andar(a*lado,550);
  x+=Math.sin(a*lado)*.7*GPS_MAP_SCALE;y-=Math.cos(a*lado)*.7*GPS_MAP_SCALE;
  check(Math.hypot(visualPos.x-x,visualPos.y-y)<.001);
  check(JSON.stringify(gpsPath.slice(0,-1))===antes);
 }
}
reiniciar();
for(let i=0;i<10;i++)andar(0,500);
for(let i=0;i<10;i++)andar(pi+.03,500);
check(Math.abs(visualPos.x-(500-7*GPS_MAP_SCALE*Math.sin(.03)))<.001);
reiniciar();
$('passos10').value='14';$('passos10').oninput();check($('passoCm').value==='71');
$('passoCm').value='70';$('passoCm').onchange();
for(let i=0;i<10;i++)andar(0,500);
let semAjuste=0;
for(let passo=1;passo<=4;passo++){
 for(let j=1;j<=10;j++){
  clock+=50;
  window.onMotionSensor((passo-1+j/10)*pi/4,0,true,true,false,false,clock);
 }
 atualizar();window.onMotionSensor(null,1,false,false,true,true,clock);
 semAjuste+=.7*Math.sin(passo*pi/4);
}
for(let i=0;i<10;i++)andar(pi,500);
const lateral=Math.abs(visualPos.x-500)/GPS_MAP_SCALE;
check(lateral<semAjuste*.6&&lateral>0);
check(sensorStepCount===24);
orientacoes.length=0;
for(let i=0;i<10;i++)orientacoes.push({t:i*40,h:(i%2?1:-1)*(pi-.03)});
check(Math.abs(estimarPasso(360,0).hd)>3.10&&estimarPasso(360,0).fator===1);
orientacoes.push({t:800,h:0});
check(Math.abs(estimarPasso(360,0).hd)>3.10);

let aberturas=0,paradas=0,preferencia;
const stream={getTracks:()=>[{stop:()=>paradas++}]};
navigator.mediaDevices.getUserMedia=async()=>{aberturas++;return stream};
localStorage.setItem=(k,v)=>{if(k==='cameraFundo')preferencia=v};
cam.play=async()=>{};
$('tmapa').hidden=false;
const qtd=gpsPath.length;
await sincronizarCamera();check(aberturas===0);
await interruptor.onclick();check(cameraStream===stream&&preferencia==='1');
await interruptor.onclick();check(!cameraStream&&preferencia==='0'&&paradas===1&&cam.srcObject===null);
check(gpsActive&&gpsPath.length===qtd);
await interruptor.onclick();$('tmapa').hidden=true;await sincronizarCamera();
check(paradas===2&&!cameraStream&&camDesejada);
$('tmapa').hidden=false;await sincronizarCamera();check(cameraStream===stream);
await interruptor.onclick();
let liberar;
navigator.mediaDevices.getUserMedia=()=>new Promise(r=>liberar=r);
const pendente=interruptor.onclick();await interruptor.onclick();liberar(stream);await pendente;
check(!cameraStream&&paradas===4&&cam.style.display==='none');
navigator.mediaDevices.getUserMedia=async()=>{throw {name:'NotAllowedError'}};
await interruptor.onclick();check(!camDesejada&&!!camErro&&gpsActive&&gpsPath.length===qtd);
check(canalDaFreq(5955)===1&&canalDaFreq(7115)===233&&canalDaFreq(5956)===null);
AndroidWifi.scanResults=()=>JSON.stringify([{ssid:'6',frequency:5975,rssi:-50,channelWidthMhz:20,ageSeconds:1},{ssid:'5',frequency:5180,rssi:-50}]);
await buscarCanais(6);check(leiturasCanais[6].length===1&&$('chart6').innerHTML.includes('<rect'));
check(sugerir(24,[{frequency:2412,rssi:-30,ageSeconds:2,channelWidthMhz:20}]).includes('6, 11'));
check(sugerir(24,[{frequency:2412,rssi:-30,ageSeconds:120}]).includes('Sem leituras'));
const ap={ssid:'Rede',bssid:'00:11:22:33:44:55',v:-55,t:0},ap2={...ap,bssid:'00:11:22:33:44:66',t:500};
check(eventos([ap,ap2]).length===1);
check(eventos([ap,ap]).length===0&&eventos([ap,{...ap2,ssid:'Outra'}]).length===0);
check(linhaPing({sent:6,received:3,ms:12,jitter:2}).includes('50%'));
check(linhaPing({sent:6,received:0}).includes('ICMP'));
check(avaliar(net,{router:{sent:6,received:5,ms:35}}).includes('instável'));
check(resumoPontos([{v:-60},{v:-80}]).good===50);
$('visualAR').checked=true;
window.poseVisual(0,0);check(distanciaVisual(12)===12);
clock+=500;window.poseVisual(.4,0);check(distanciaVisual(12)<12);
clock+=600;check(distanciaVisual(12)===12);
window.falhaVisual();check(!$('visualAR').checked&&gpsActive);
reiniciar();
const inicio=gpsPath[0];
net.bssid='01:23:45:67:89:ab';andar(0,500);
check(inicio.segmento!==gpsPath[1].segmento&&trechoContinuo(inicio,gpsPath[1]));
net.rssi=-127;andar(0,500);
check(gpsPath[2].v==null&&pts.length===2);
net.rssi=-62;andar(0,500);
check(gpsPath[3].v===-62&&pts.length===3);
let cinza=0,cor=0,contorno=0;
ctx.stroke=()=>{if(ctx.lineWidth===18)contorno++;if(ctx.lineWidth===16){if(ctx.strokeStyle==='#94a3b8')cinza++;else cor++}};
draw();check(cinza===2&&cor===1&&contorno===1);
const ultimo=gpsPath[3];
$('gpsStop').onclick();$('gpsStart').onclick();check(!trechoContinuo(ultimo,gpsPath[4]));
check(!trechoContinuo(inicio,{...ultimo,x:inicio.x+GPS_MAP_SCALE*4}));
net.rssi=-127;atualizar();net.rssi=-64;registrarAmostra('sensor',visualPos.x+5,visualPos.y);
check(gpsPath.at(-1).v===-64);
return n})()`);
run().then(n=>console.log(n+" verificações aprovadas")).catch(err=>{console.error(err);process.exitCode=1});
