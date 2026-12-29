const html=require("fs").readFileSync("app/src/main/assets/index.html","utf8");
if(html.includes('id="retorno"')||html.includes('passoGuiado'))throw Error('Retorno guiado presente');
const run=new Function(`let clock=100000,Date={now:()=>clock},els={},noop=()=>{},ctx=new Proxy({createRadialGradient:()=>({addColorStop:noop})},{get:(o,k)=>o[k]||noop}),saved;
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
ctx.stroke=()=>{if(ctx.lineWidth===8)linha++};
ctx.moveTo=(x,y)=>{if(x===0&&y===-22)seta++};
draw();
check(pontos===0);
check(calorVisivel>0&&linha>0&&seta===1);
$('alinhar').checked=true;$('passoCm').value='70';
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
for(let i=0;i<10;i++)andar(pi+.03,850);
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
check(!volta&&visualPos.x<500);
reiniciar();$('alinhar').checked=false;
andar(0,500);andar(0,500);andar(pi+.06,500);
check(!volta&&visualPos.x<500);
$('alinhar').checked=true;

reiniciar();
for(let i=0;i<9;i++)andar(0,500);
andar(pi-.4,500);andar(pi,500);andar(pi,500);
check(volta&&Math.abs(visualPos.x-500)<.01);
for(let i=0;i<6;i++)andar(pi,500);
check(Math.hypot(visualPos.x-500,visualPos.y-600)<.01);
for(const lado of [-1,1]){
 reiniciar();
 for(let i=0;i<10;i++)andar(0,500);
 for(const a of [.62,1.26,1.88,2.51])andar(a*lado,450);
 for(let i=0;i<10;i++)andar(lado*(pi-.12),650);
 check(Math.hypot(visualPos.x-500,visualPos.y-600)<.01);
 check(gpsPath.length===25&&pts.length===25&&sensorStepCount===24);
 check(Math.abs(fusao.dist-14)<.001);
 check(gpsPath.slice(15).every((p,i)=>Math.hypot(p.x-gpsPath[9-i].x,p.y-gpsPath[9-i].y)<.01));
 $('alinhar').checked=false;$('alinhar').onchange();
 check(Math.abs(visualPos.x-500)>GPS_MAP_SCALE);
 $('alinhar').checked=true;$('alinhar').onchange();
 check(Math.hypot(visualPos.x-500,visualPos.y-600)<.01);
}
reiniciar();
for(let i=0;i<7;i++)andar(0,500);
for(let i=0;i<5;i++)andar(-pi/2,500);
for(const a of [-.8,0,.8])andar(a,500);
for(let i=0;i<5;i++)andar(pi/2+.12,500);
for(let i=0;i<7;i++)andar(pi-.08,500);
check(Math.hypot(visualPos.x-500,visualPos.y-600)<.01);
reiniciar();
for(let i=0;i<6;i++)andar(0,500);
for(const a of [.7,1.5,2.3,pi,pi])andar(a,500);
const posVolta={...visualPos};
andar(pi/2,500);
check(!volta&&visualPos.x>posVolta.x);
return n})()`);
run().then(n=>console.log(n+" verificações aprovadas")).catch(err=>{console.error(err);process.exitCode=1});
