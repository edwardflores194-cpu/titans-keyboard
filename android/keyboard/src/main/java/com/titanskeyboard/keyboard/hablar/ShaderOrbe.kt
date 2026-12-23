package com.titanskeyboard.keyboard.hablar

/**
 * 1.5.0 · El orbe de la referencia de diseño, pasado de WebGL (GLSL) a AGSL casi línea por línea: esfera de cristal
 * con oro líquido en remolinos, halo, rayos, chispas en órbita y el destello del nacimiento. Diferencias:
 * - «px» llega ya con el origen arriba a la izquierda, y el destello se mide en dp y no en píxeles;
 * - los rayos y las chispas dan la vuelta completa sin costura (en la referencia se cortaban a la izquierda);
 * - lo de afuera se apaga antes del borde del cuadro que se dibuja (así no se pinta toda la pantalla);
 * - el color nunca pasa de su opacidad, como exige Android (alfa premultiplicado).
 */
internal object ShaderOrbe {
    /** Hasta dónde llega lo que se dibuja alrededor de la esfera, en radios. */
    const val ALCANCE = 2.3f

    const val AGSL = """
uniform float2 centro; uniform float R; uniform float base; uniform float t; uniform float flujo;
uniform float voz; uniform float abre; uniform float punto;
float h(float2 p){p=fract(p*float2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float n(float2 p){float2 i=floor(p);float2 f=fract(p);f=f*f*(3.0-2.0*f);
  return mix(mix(h(i),h(i+float2(1.0,0.0)),f.x),mix(h(i+float2(0.0,1.0)),h(i+float2(1.0,1.0)),f.x),f.y);}
float vuelta(float x,float p,float t){float i=floor(x);float g=floor(t);float2 f=float2(x-i,t-g);f=f*f*(3.0-2.0*f);
  float a=mod(i,p);float b=mod(i+1.0,p);
  return mix(mix(h(float2(a,g)),h(float2(b,g)),f.x),mix(h(float2(a,g+1.0)),h(float2(b,g+1.0)),f.x),f.y);}
float fbm(float2 p){float a=0.55;float s=0.0;
  for(int i=0;i<3;i++){s+=a*n(p);p=float2x2(1.6,1.2,-1.2,1.6)*p;a*=0.45;}return s;}
float2 remolino(float2 p,float2 c,float fuerza,float radio){float2 d=p-c;float a=fuerza*exp(-dot(d,d)/(radio*radio));
  float s=sin(a);float k=cos(a);return c+float2x2(k,s,-s,k)*d;}
half4 main(float2 px){
  float2 lejos=px-centro;
  float2 p=lejos/max(R,1.0); float d=length(p); float ang=atan(p.y,p.x);
  float3 col=float3(0.0); float alfa=0.0;
  float orilla=1.0-smoothstep(1.7,2.28,length(lejos)/base);
  if(d>0.98){
    float giro=ang/6.2831853+0.5;
    float halo=exp(-max(d-1.0,0.0)*4.2)*0.55;
    float rayos=pow(vuelta(giro*57.0,57.0,t*0.6)*vuelta(giro*145.0,145.0,40.0-t*0.9),2.0)*exp(-max(d-1.0,0.0)*2.4)*(0.3+2.8*voz);
    float fuera=smoothstep(0.985,1.01,d);
    col+=float3(1.0,0.80,0.48)*(halo+rayos)*fuera; alfa+=(halo+rayos)*fuera;
    for(int k=0;k<2;k++){
      float fk=float(k); float N=46.0+fk*30.0;
      float a2=ang+t*(0.18-0.3*fk); float celda=floor(a2/6.28318*N);
      float cual=mod(celda,N);
      float r0=1.14+fk*0.13+0.07*h(float2(cual,fk))+0.02*sin(t*2.0+cual);
      float a0=(celda+0.5)/N*6.28318;
      float2 dif=float2((a2-a0)*d,d-r0);
      float tam=0.008+0.012*h(float2(cual,7.0+fk));
      float brillo=exp(-dot(dif,dif)/(tam*tam))*step(0.45,h(float2(cual,3.0+fk)))*(0.55+0.45*sin(t*3.0+cual*5.0));
      col+=float3(1.0,0.88,0.6)*brillo; alfa+=brillo;
    }
    col*=orilla; alfa*=orilla;
  }
  if(d<1.02){
    float z=sqrt(max(1.0-d*d,0.0));
    float2 q=p/(0.62+0.38*z);
    float f=flujo;
    q=remolino(q,0.52*float2(cos(f*0.31),sin(f*0.37)),4.2*sin(f*0.23+1.0),0.55);
    q=remolino(q,0.55*float2(cos(-f*0.27+2.2),sin(f*0.29+2.2)),-4.6*cos(f*0.19),0.50);
    q=remolino(q,0.58*float2(cos(f*0.21+4.3),sin(-f*0.33+4.3)),3.8*sin(f*0.17+3.0),0.45);
    q=remolino(q,float2(0.1*sin(f*0.4),0.1*cos(f*0.35)),1.6*sin(f*0.15),0.8);
    q=remolino(q,0.6*float2(cos(f*0.25+1.1),sin(f*0.22+1.1)),3.6*cos(f*0.21),0.34);
    q=remolino(q,0.6*float2(cos(-f*0.23+5.3),sin(f*0.26+5.3)),-3.6*sin(f*0.18+2.0),0.34);
    float2 w=float2(fbm(q*1.5+float2(0.0,f*0.12)),fbm(q*1.5+float2(5.2,-f*0.1)));
    float m=fbm(q*1.25+1.7*w);
    float v=m*25.0+q.x*2.4-f*0.25;
    float banda=0.5+0.5*sin(v);
    float hilo=pow(1.0-abs(sin(v*0.5+1.3)),9.0);
    float fino=pow(1.0-abs(sin(v*1.5+w.x*6.0)),16.0);
    float masa=fbm(q*1.1+w*1.3+3.0);
    float3 c=mix(float3(0.36,0.23,0.11),float3(0.72,0.53,0.31),smoothstep(0.25,0.6,masa));
    c=mix(c,float3(0.91,0.75,0.55),smoothstep(0.2,0.95,banda)*0.85);
    c=mix(c,float3(0.95,0.82,0.66),smoothstep(0.55,0.72,masa)*0.7);
    c+=float3(1.0,0.86,0.56)*hilo*0.62+float3(1.0,0.95,0.82)*fino*0.3*smoothstep(0.3,0.7,w.y);
    c+=float3(1.0,0.9,0.68)*exp(-d*d*9.0)*(0.12+0.5*voz);
    float borde=pow(1.0-z,2.6);
    c=mix(c,float3(1.0,0.90,0.70),borde*0.85);
    c*=1.0-0.22*smoothstep(0.55,0.92,d)*(1.0-smoothstep(0.92,1.0,d));
    float2 l=p-float2(-0.46,-0.52);
    c+=float3(1.0)*exp(-dot(l,l)*26.0)*0.38;
    c+=float3(1.0,0.97,0.9)*(1.0-smoothstep(0.0,0.035,abs(d-0.93)))*smoothstep(0.2,1.0,dot(p/max(d,0.001),float2(-0.6,-0.8)))*0.55;
    c+=float3(1.0,0.82,0.5)*smoothstep(0.3,1.0,dot(p,float2(0.55,0.75)))*borde*0.8;
    float dentro=1.0-smoothstep(0.992,1.008,d);
    col=mix(col,c,dentro); alfa=mix(alfa,1.0,dentro);
  }
  float2 e=lejos*punto;
  float chispa=(1.0-abre)*step(0.001,abre)*(exp(-abs(e.x)*0.6)*exp(-abs(e.y)*0.02)+exp(-length(e)*0.08))*orilla;
  col+=float3(1.0,0.9,0.7)*chispa; alfa+=chispa;
  float ver=smoothstep(0.0,0.25,abre);
  col=col*ver+float3(1.0,0.9,0.7)*chispa*(1.0-ver);
  alfa=clamp(alfa,0.0,1.0)*max(ver,step(0.001,abre));
  return half4(half3(clamp(col,float3(0.0),float3(alfa))),half(alfa));
}
"""
}

/** El movimiento del orbe (las mismas cuentas de la referencia), aparte del dibujo para poder probarlo. */
internal class MovimientoOrbe {
    var abre = 0f
        private set
    var voz = 0f
        private set
    var flujo = 2f
        private set
    var t = 0f
        private set

    /** [nivel]: volumen real (micrófono o voz), o null si no se sabe. */
    fun avanzar(segundos: Float, abierto: Boolean, fase: FaseHablar, nivel: Float?) {
        val dt = segundos.coerceIn(0f, .05f)
        t += dt
        abre += ((if (abierto) 1f else 0f) - abre) * minOf(1f, dt * 4.5f)
        if (!abierto && abre < .01f) abre = 0f
        val meta = when (fase) {
            FaseHablar.HABLANDO -> nivel ?: maxOf(0f, .45f + .35f * sen(t * 7.3f) * sen(t * 3.1f) + .25f * sen(t * 12.7f))
            FaseHablar.ESCUCHANDO -> .08f + .8f * (nivel ?: 0f)
            FaseHablar.PENSANDO -> .2f + .14f * sen(t * 3.4f)
            else -> .08f
        }
        voz += (meta.coerceIn(0f, 1f) - voz) * minOf(1f, dt * 9f)
        flujo += dt * when (fase) {
            FaseHablar.HABLANDO -> 1.5f + voz
            FaseHablar.PENSANDO -> 2.2f
            else -> .75f + voz * .6f
        }
    }

    /** Vuelve a nacer desde el destello. */
    fun nacer() { abre = 0f }

    /** Sin animaciones: ya abierto y quieto. */
    fun quieto(abierto: Boolean) {
        abre = if (abierto) 1f else 0f
        voz = .08f
    }

    /** Radio de la esfera ahora mismo: nace, respira y crece un poco con la voz. */
    fun radio(base: Float, quieto: Boolean = false): Float {
        val e = if (abre < .001f) 0f else Math.pow(maxOf(0.0, (abre - .12) / .88), .8).toFloat()
        return base * e * (1f + (if (quieto) 0f else .035f * sen(t * 1.9f)) + .07f * voz)
    }

    private fun sen(x: Float) = kotlin.math.sin(x)
}
