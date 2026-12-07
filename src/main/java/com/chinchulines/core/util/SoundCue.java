package com.chinchulines.core.util;

/** Un sonido configurable: id (vanilla o de resource pack), volumen, tono y retraso en ticks. */
public class SoundCue {
	public String id = "";
	public float volume = 1.0f;
	public float pitch = 1.0f;
	public int delayTicks = 0;

	public SoundCue() {
	}

	public SoundCue(String id, float volume, float pitch, int delayTicks) {
		this.id = id;
		this.volume = volume;
		this.pitch = pitch;
		this.delayTicks = delayTicks;
	}
}
