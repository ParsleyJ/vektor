package com.parsleyj.vektor.samples.slots

/**
 * A 200 by 100 board with six clipped tiles (tiles 3 and 5 have irregular corners), a gradient
 * band multiplied over the tiles, outline rings, a corner shape and a bar above them, two text boxes, an input-target placeholder and an
 * `overlay` group. The `decor` group holds the background (`bg`) and a ruled line.
 */
internal val REFERENCE_BOARD_SVG: String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
      <defs>
        <linearGradient id="bandShade" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color="#ffffff"/>
          <stop offset="0.5" stop-color="#64748b"/>
          <stop offset="1" stop-color="#ffffff"/>
        </linearGradient>
        <clipPath id="clip1"><rect x="8" y="8" width="40" height="36" rx="5"/></clipPath>
        <clipPath id="clip2"><rect x="52" y="8" width="30" height="36" rx="5"/></clipPath>
        <clipPath id="clip3"><path d="M90 20 L112 20 L116 28 L116 60 L98 60 L98 50 L84 50 L84 26 Z"/></clipPath>
        <clipPath id="clip4"><rect x="8" y="52" width="40" height="40" rx="5"/></clipPath>
        <clipPath id="clip5"><path d="M120 8 L154 8 L154 36 A8 8 0 0 1 146 44 L120 44 Z"/></clipPath>
        <clipPath id="clip6"><rect x="158" y="8" width="34" height="40" rx="5"/></clipPath>
      </defs>
      <g id="decor">
        <rect id="bg" x="0" y="0" width="200" height="100" fill="#e4ebf0"/>
        <path d="M0 92 H200" stroke="#94a3b8" stroke-width="2"/>
      </g>
      <rect id="tile1" x="8" y="8" width="40" height="36" fill="#6c9ac4" clip-path="url(#clip1)"/>
      <rect id="tile2" x="52" y="8" width="30" height="36" fill="#8fbf8f" clip-path="url(#clip2)"/>
      <rect id="tile3" x="84" y="20" width="32" height="40" fill="#e0a458" clip-path="url(#clip3)"/>
      <rect id="tile4" x="8" y="52" width="40" height="40" fill="#c47a8a" clip-path="url(#clip4)"/>
      <rect id="tile5" x="120" y="8" width="34" height="36" fill="#9a8cc4" clip-path="url(#clip5)"/>
      <rect id="tile6" x="158" y="8" width="34" height="40" fill="#5fb3b3" clip-path="url(#clip6)"/>
      <rect id="band" x="0" y="30" width="200" height="12" fill="url(#bandShade)" style="mix-blend-mode:multiply"/>
      <g id="frames" fill="none" stroke="#64748b" stroke-width="1.5">
        <rect x="6" y="6" width="44" height="40"/>
        <rect x="50" y="6" width="34" height="40"/>
        <rect x="82" y="18" width="36" height="44"/>
        <rect x="6" y="50" width="44" height="44"/>
        <rect x="118" y="6" width="38" height="40"/>
        <rect x="156" y="6" width="38" height="44"/>
      </g>
      <path id="cornerArt" d="M84 12 L108 12 L108 24 Z" fill="#467a8c"/>
      <rect id="bar" x="84" y="78" width="32" height="2" fill="#475569"/>
      <rect id="textbox1" x="52" y="52" width="30" height="36" fill="#ffffff" stroke="#cccccc" stroke-width="0.5"/>
      <text id="label1" x="55" y="62" font-size="5" fill="#333333">Label A</text>
      <rect id="textbox2" x="120" y="52" width="30" height="36" fill="#ffffff" stroke="#cccccc" stroke-width="0.5"/>
      <text id="label2" x="123" y="62" font-size="5" fill="#333333">Label B</text>
      <rect id="placeholder" x="170" y="52" width="22" height="40" fill="#dddddd" stroke="#999999" stroke-width="0.8"/>
      <g id="overlay"><circle id="badge" cx="100" cy="92" r="5" fill="#e63946"/></g>
    </svg>
    """.trimIndent()
