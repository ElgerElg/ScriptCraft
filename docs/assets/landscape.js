// Original pixel panorama, drawn once at native resolution. No network or animation loop.
window.SC.landscape = (() => {
  const canvas = document.createElement('canvas');
  canvas.width=400; canvas.height=128;
  canvas.className='landscape';
  canvas.setAttribute('aria-hidden','true');
  const ctx=canvas.getContext('2d');
  let seed=779;
  const rand=()=>((seed=seed*16807%2147483647)-1)/2147483646;
  const int=(n)=>Math.floor(rand()*n);
  const rect=(x,y,w,h,c)=>{
    ctx.fillStyle=c;
    ctx.fillRect(Math.round(x),Math.round(y),Math.round(w),Math.round(h));
  };
  const light=(x,y,r,color)=>{
    const g=ctx.createRadialGradient(x,y,0,x,y,r);
    g.addColorStop(0,color);g.addColorStop(1,color.slice(0,7)+'00');
    rect(x-r,y-r,r*2,r*2,g);
  };
  function pine(x,y,h,shadow,mid,leaf){
    rect(x-1,y-h,2,h,shadow);
    for(let i=0;i<6;i++){
      const w=Math.round((i+1)*h/34)+1,top=y-h+Math.round(i*h*.124);
      const step=Math.max(1,Math.round(h/24));
      for(let j=0;j<4;j++){
        const a=Math.ceil(w*(j+1)/4);
        rect(x-a,top+step*j,2*a+1,step+1,shadow);
        if(j!==3){
          rect(x-a,top+step*j,a+1+int(a),step,mid);
          rect(x-a,top+step*j,Math.max(1,int(a)),step,leaf);
        }
      }
    }
  }
  const sky=ctx.createLinearGradient(0,0,0,110);
  ['#0b1933','#124063','#299baa','#aaf0d4'].forEach((c,i)=>sky.addColorStop(i/3,c));
  rect(0,0,400,128,sky);
  // Distant light, stars and stepped clouds.
  light(251,47,92,'#33ebdc8a');
  for(let i=0;i<160;i++){
    const x=int(400),y=int(63);
    if(i%19===0){rect(x-1,y,3,1,'#80ecedaa');rect(x,y-1,1,3,'#80ecedaa')}
    rect(x,y,1,1,['#ddfff9','#91f2e9','#a0d6ff75'][int(3)]);
  }
  light(244,31,33,'#9affea99');
  light(244,31,17,'#d1fffcad');
  rect(235,22,18,18,'#e1fff3');
  rect(235,26,4,5,'#c4f9e9');rect(245,34,5,4,'#ccfff2');
  for(let i=0;i<33;i++){
    const x=125+int(300), y=30+int(38);
    rect(x,y,15+int(40),2,'#67f8dc20'); rect(x+8,y-2,10+int(12),2,'#82f7f21c');
    rect(x-3,y+2,25+int(19),1,'#beffff33');
  }
  for(let layer=0;layer<4;layer++){
    const colors=['#348596','#21667d','#124562','#0d3049'];
    let y=0;
    for(let x=0;x<400;x+=3){
      const t=x+layer*33;
      const ridge=Math.sin(t/23)+Math.cos(t/11)*.37+Math.sin(t/6)*.15;
      y= Math.round((59+13*layer+ridge*13+Math.sin(t/41)*6+int(3))/3)*3;
      rect(x,y,3,128-y,colors[layer]);
      if(layer<2){
        rect(x,y,3,3+int(10),'#71cbdc32');
        if(rand()>.54)rect(x,y+6,3,12,'#102f531a');
      }else if(rand()>.24) pine(x,y+4,6+int(6+layer*2),colors[layer],colors[layer],colors[layer]);
    }
  }
  rect(0,103,400,25,'#165572');
  for(let i=0;i<350;i++)rect(int(400),103+int(25),int(12),1,rand()<.55?'#35acb758':'#08263a44');
  for(let i=0;i<40;i++) rect(243+int(26)-13,104+int(24),1+int(12),1,'#96f6e783');
  for(let i=0;i<11;i++)pine(140+int(66),118,17+int(24),'#0a2232','#0a2e42','#104657');
  for(let i=0;i<11;i++)pine(352+int(52),105,30+int(53),'#081e2c','#0b3040','#165063');

  // A terraced block cliff with grassy overhangs.
  function block(x,y){
    rect(x,y,10,128-y,'#0c1c2c');
    for(let i=y;i<128;i+=4){
      rect(x,i,9,4,['#122538','#183040','#11202e','#13273c'][int(4)]);
      rect(x+int(6),i,2+int(3),2,'#0d1b2b');
    }
    rect(x,y,10,6,'#195745'); rect(x,y,10,2,'#48c987');
    for(let i=0;i<5;i++)rect(x+int(9),y+2,2,1+int(7),rand()>.5?'#108169':'#1b634e');
    for(let i=0;i<4;i++)rect(x+int(9),y-int(4),1,3,'#41c680');
    rect(x,y,8,1,'#88fcb4');
  }
  [121,114,114,104,95,95,86,86,86,86,86,86,86,86,86,80,80,74].forEach((h,i)=>block(220+10*i,h));
  pine(289,87,48,'#0a2930','#105345','#2c9365');
  pine(367,84,64,'#0a222c','#0d463e','#177f59');
  pine(386,75,58,'#071928','#0d3534','#185947');
  pine(274,95,33,'#0a2734','#145047','#208364');
  // Tiny timber workshop with a stepped, overhanging slate roof.
  rect(302,59,52,27,'#422f32');
  for(let y=60;y<86;y+=4){
    rect(304,y,48,3,'#915339');rect(335,y,17,3,'#633939');
    rect(306+int(25),y,4+int(9),1,'#bf7850');
  }
  for (const x of [302,331,351]){
    rect(x,57,4,29,'#302231');rect(x,57,1,29,'#9f6247');
  }
  for(let i=0;i<6;i++)rect(302+i*3,59-i*3,33-i*6,3,'#8e5032');
  rect(337,32,7,20,'#1b3441');rect(336,32,9,3,'#385265');
  for(let i=0;i<4;i++)rect(338+i*2,28-i*6,4+i,3+i,'#b8ffff38');
  for(let i=0;i<8;i++){
    const x=317-3*i,y=40+i*3;
    rect(x,y,6,5,'#312334');rect(x,y,5,2,'#d88e4b');
    rect(320+i*3,y,18,5,'#102135');rect(320+i*3,y,18,2,'#266271');
    rect(320+i*3,y,5,3,'#2b2b37');rect(320+i*3,y,5,1,'#d57f3c');
    rect(327+i*3+int(6),y,4,1,'#428498');
  }
  rect(318,68,10,18,'#382531');rect(319,69,7,16,'#6c3d28');rect(320,71,5,6,'#ffb346');
  for(const x of [308,339]){
    rect(x-1,66,10,13,'#341f29');rect(x,67,8,10,'#ffb638');
    rect(x+1,68,6,7,'#fff3a4');rect(x+3,67,1,10,'#ac6427');rect(x,71,8,1,'#ac6427');
    light(x+4,71,19,'#ff9d366b');
  }
  for(const x of [298,356]){
    rect(x,62,1,6,'#231727');rect(x-1,67,3,4,'#fff4a3');light(x,69,10,'#ffbb4299');
  }
  for(let k=0;k<6;k++){
    const x=320-k*4,y=85+k*4;
    rect(x,y,12,4,'#472f32');rect(x,y,12,2,'#c58348');rect(x+6,y,5,1,'#f7b858');
  }
  for(let i=0;i<8;i++)rect(280+i,86,1,44,['#7df9ee','#38ccdb','#239ec5','#2cbedb'][int(4)]);
  for(let i=0;i<21;i++)rect(280+int(8),86+int(40),1,2+int(6),'#e1ffff81');
  for(let i=0;i<65;i++){
    const x=316+int(84),y=91+int(37);
    rect(x,y,10,128-y,'#091d26');rect(x,y,9,3,'#0c4339');rect(x,y,4,2,'#19674a');
  }
  pine(379,114,56,'#061520','#0a2b2c','#15523e');
  pine(399,126,72,'#061420','#0a2331','#0c4039');
  for(let i=0;i<27;i++){
    const x=205+int(195), y=64+int(65);
    light(x,y,5,'#72ffe686');rect(x,y,1,1,'#98ffdb');
  }
  return canvas;
})();
