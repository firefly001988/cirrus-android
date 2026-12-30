package dev.cirrus.port.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

/** The original four-colour Oklab wave in AGSL. The uniforms change at the
 * selected frame boundary. No fullscreen bitmap or CPU pixel loop on API 33+. */
internal interface IsolationShader {
    fun draw(scope: DrawScope, palette: Array<FloatArray>, seconds: Float)
}

internal fun isolationShader(hardwareAccelerated: Boolean): IsolationShader? =
    if (Build.VERSION.SDK_INT >= 33 && hardwareAccelerated) runCatching { AndroidIsolationShader() }.getOrNull()
    else null

@RequiresApi(33)
private class AndroidIsolationShader : IsolationShader {
    private val shader = RuntimeShader(ISOLATION_AGSL)
    private val brush = ShaderBrush(shader)
    private var palette: Array<FloatArray>? = null
    private var width = 0f
    private var height = 0f

    override fun draw(scope: DrawScope, palette: Array<FloatArray>, seconds: Float) {
        if (this.palette !== palette) {
            this.palette = palette
            palette.forEachIndexed { i, color -> shader.setFloatUniform("tone$i", color) }
        }
        if (scope.size.width != width || scope.size.height != height) {
            width = scope.size.width
            height = scope.size.height
            shader.setFloatUniform("resolution", width, height)
        }
        shader.setFloatUniform("seconds", seconds)
        with(scope) { drawRect(brush) }
    }
}

private const val ISOLATION_AGSL = """
uniform float2 resolution;
uniform float seconds;
uniform float3 tone0;
uniform float3 tone1;
uniform float3 tone2;
uniform float3 tone3;

float2 corner(float2 p) {
    float2 v = float2(dot(p, float2(2127.1,81.17)), dot(p, float2(1269.5,283.37)));
    return fract(sin(v)*43758.5453)*2.0-1.0;
}

float wave(float2 p) {
    float2 i=floor(p);
    float2 f=fract(p);
    float2 u=f*f*(3.0-2.0*f);
    float a=dot(corner(i), f);
    float b=dot(corner(i+float2(1,0)),f-float2(1,0));
    float c=dot(corner(i+float2(0,1)),f-float2(0,1));
    float d=dot(corner(i+float2(1,1)),f-float2(1,1));
    return mix(mix(a,b,u.x),mix(c,d,u.x),u.y);
}

float3 rgb(float3 lab) {
    float3 q = float3(
        dot(lab,float3(1,.39633778,.21580376)),
        dot(lab,float3(1,-.10556135,-.06385417)),
        dot(lab,float3(1,-.08948418,-1.29148555))
    );
    q = q*q*q;
    float3 linear = float3(
        dot(q,float3(4.07674166,-3.30771159,.23096993)),
        dot(q,float3(-1.268438,2.6097574,-.3413194)),
        dot(q,float3(-.00419609,-.70341861,1.70761470))
    );
    return fromLinearSrgb(clamp(linear,0.0,1.0));
}

half4 main(float2 coord) {
    float2 p=coord/resolution-0.5;
    float angle=(wave(float2(seconds*.1,p.x*p.y))*2.0+1.0)*3.14159265;
    float c=cos(angle);
    float s=sin(angle);
    float2 r=float2(p.x*c-p.y*s,p.x*s+p.y*c);
    r.x+=sin(r.y*5.0+seconds*.75)/25.0;
    r.y+=sin(r.x*7.5+seconds*.75)/12.5;
    float x=smoothstep(-.3,.2,dot(r,float2(.9961947,.08715574)));
    float y=1.0-smoothstep(-.3,.5,r.y);
    float3 color=rgb(mix(mix(tone0,tone1,x),mix(tone2,tone3,x),y));
    float grain=(fract(dot(coord,float2(.75487766,.56984029)))-.5)/255.0;
    return half4(clamp(color+grain,0.0,1.0),1.0);
}
"""
