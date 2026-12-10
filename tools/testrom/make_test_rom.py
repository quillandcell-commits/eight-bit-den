#!/usr/bin/env python3
"""
"Den Test Pattern" for 8-Bit Den: a tiny NES program used by the native tests and the
on-device boot test. Released into the public domain (CC0 1.0) by Quill and Cell LLC.

It contains no Nintendo code or data: a 16 KB NROM (mapper 0) program with battery-backed
work RAM, assembled by the small 6502 assembler below (no toolchain needed).

What it does (the tests rely on every line of this):
  * background: a pattern of two tiles; the picture scrolls 1 pixel per frame (X scroll = $12)
  * backdrop colour: blue ($12); B held -> red ($16); Zapper trigger (port 2) -> green ($1A)
  * sound: pulse 1 plays a constant ~440 Hz square wave
  * A held: battery RAM $6000 counts up once per frame, $6001 = $5A (the tests check the .srm)
  * zero page $12 is the scroll counter (a RAM cheat that freezes it stops the scrolling)
  * the NMI handler starts at $C0E0; its first "LDA #$12" operand ($C0F7) is the blue
    backdrop colour (a ROM cheat changes it)

    python3 tools/testrom/make_test_rom.py   ->  app/src/main/assets/testrom/den_test_pattern.nes
"""
import os
import sys

# ------------------------------------------------------------------------------------------
# A minimal two-pass 6502 assembler (only the instructions and modes this program uses)
# ------------------------------------------------------------------------------------------
OPS = {
    # mnemonic: {mode: opcode}
    "LDA": {"imm": 0xA9, "zp": 0xA5, "abs": 0xAD, "absx": 0xBD},
    "LDX": {"imm": 0xA2, "zp": 0xA6, "abs": 0xAE},
    "LDY": {"imm": 0xA0, "zp": 0xA4},
    "STA": {"zp": 0x85, "abs": 0x8D, "absx": 0x9D},
    "STX": {"zp": 0x86, "abs": 0x8E},
    "AND": {"imm": 0x29, "zp": 0x25},
    "ORA": {"imm": 0x09},
    "CMP": {"imm": 0xC9},
    "CPX": {"imm": 0xE0},
    "CPY": {"imm": 0xC0},
    "BIT": {"abs": 0x2C},
    "INC": {"zp": 0xE6, "abs": 0xEE},
    "LSR": {"impl": 0x4A},
    "ROL": {"zp": 0x26},
    "TXS": {"impl": 0x9A}, "TAX": {"impl": 0xAA}, "TXA": {"impl": 0x8A},
    "PHA": {"impl": 0x48}, "PLA": {"impl": 0x68},
    "INX": {"impl": 0xE8}, "INY": {"impl": 0xC8}, "DEY": {"impl": 0x88}, "DEX": {"impl": 0xCA},
    "SEI": {"impl": 0x78}, "CLD": {"impl": 0xD8}, "RTI": {"impl": 0x40},
    "JMP": {"abs": 0x4C},
    "BPL": {"rel": 0x10}, "BNE": {"rel": 0xD0}, "BEQ": {"rel": 0xF0},
}
SIZE = {"imm": 2, "zp": 2, "abs": 3, "absx": 3, "impl": 1, "rel": 2}


def assemble(lines, origin):
    labels, out = {}, bytearray()

    def parse(text, pc):
        text = text.split(";")[0].strip()
        if not text:
            return None
        if text.endswith(":"):
            return ("label", text[:-1])
        if text.startswith(".org"):
            return ("org", int(text.split()[1].replace("$", "0x"), 0))
        if text.startswith(".byte"):
            return ("bytes", [int(b.strip().replace("$", "0x"), 0) for b in text[5:].split(",")])
        parts = text.split(None, 1)
        mn = parts[0].upper()
        arg = parts[1].strip() if len(parts) > 1 else ""
        modes = OPS[mn]
        if not arg:
            return ("op", mn, "impl", None)
        if "rel" in modes:
            return ("op", mn, "rel", arg)
        if arg.startswith("#"):
            return ("op", mn, "imm", arg[1:])
        if arg.upper().endswith(",X"):
            return ("op", mn, "absx", arg[:-2])
        if arg.startswith("$") and len(arg) <= 3 and "zp" in modes:
            return ("op", mn, "zp", arg)
        return ("op", mn, "abs", arg)

    def value(expr):
        expr = expr.strip()
        if expr.startswith("<"):
            return value(expr[1:]) & 0xFF
        if expr.startswith(">"):
            return value(expr[1:]) >> 8
        if expr.startswith("$"):
            return int(expr[1:], 16)
        if expr[0].isdigit():
            return int(expr)
        return labels[expr]

    for pass_no in (1, 2):
        pc, out = origin, bytearray()
        for line in lines:
            item = parse(line, pc)
            if item is None:
                continue
            kind = item[0]
            if kind == "label":
                labels[item[1]] = pc
            elif kind == "org":
                pad = item[1] - pc
                assert pad >= 0, f"org {item[1]:04X} behind pc {pc:04X}"
                out += bytes([0xEA] * pad)  # NOP filler
                pc = item[1]
            elif kind == "bytes":
                out += bytes(item[1])
                pc += len(item[1])
            else:
                _, mn, mode, arg = item
                op = OPS[mn][mode]
                out.append(op)
                if mode in ("imm", "zp"):
                    out.append(value(arg) & 0xFF if pass_no == 2 else 0)
                elif mode in ("abs", "absx"):
                    v = value(arg) if pass_no == 2 else 0
                    out += bytes([v & 0xFF, v >> 8])
                elif mode == "rel":
                    if pass_no == 2:
                        off = value(arg) - (pc + 2)
                        assert -128 <= off <= 127, f"branch too far: {line}"
                        out.append(off & 0xFF)
                    else:
                        out.append(0)
                pc += SIZE[mode]
    return bytes(out), labels


PROGRAM = """
.org $C000
reset:
    SEI
    CLD
    LDX #$40
    STX $4017          ; APU frame IRQ off
    LDX #$FF
    TXS
    INX
    STX $2000          ; NMI off
    STX $2001          ; rendering off
    STX $4010          ; DMC IRQ off
vwait1:
    BIT $2002
    BPL vwait1
    LDA #0
    LDX #0
clear:
    STA $0000,X
    STA $0100,X
    STA $0300,X
    STA $0400,X
    STA $0500,X
    STA $0600,X
    STA $0700,X
    INX
    BNE clear
vwait2:
    BIT $2002
    BPL vwait2

    ; palette: backdrop blue, colours 1-3 of BG palette 0
    LDA #$3F
    STA $2006
    LDA #$00
    STA $2006
    LDX #0
pal:
    LDA palette,X
    STA $2007
    INX
    CPX #32
    BNE pal

    ; nametable $2000: 960 tiles in a pattern, then 64 attribute bytes of 0
    LDA #$20
    STA $2006
    LDA #$00
    STA $2006
    LDY #4
    LDX #0
nt:
    TXA
    AND #$03
    BNE notile2
    LDA #2
    JMP put
notile2:
    LDA #1
put:
    STA $2007
    INX
    BNE nt
    DEY
    BNE nt

    ; sound: pulse 1, duty 50 %, constant volume 15, ~440 Hz (period 253)
    LDA #$01
    STA $4015
    LDA #$BF
    STA $4000
    LDA #$08
    STA $4001          ; sweep off
    LDA #$FD
    STA $4002
    LDA #$00
    STA $4003

    LDA #$80
    STA $2000          ; NMI on
    LDA #$0A
    STA $2001          ; background on (incl. the left 8 pixels)
forever:
    JMP forever

.org $C0E0
nmi:
    PHA
    ; read pad 1 into $10 (bit 7 = A ... bit 0 = Right)
    LDA #1
    STA $4016
    LDA #0
    STA $4016
    LDX #8
readpad:
    LDA $4016
    LSR
    ROL $10
    DEX
    BNE readpad

    ; backdrop colour
    LDA #$12           ; blue (ROM cheat target: this operand byte, $C0F7)
    STA $14
    LDA $10
    AND #$40           ; B
    BEQ notb
    LDA #$16           ; red
    STA $14
notb:
    LDA $4017          ; Zapper in port 2: bit 4 = trigger
    AND #$10
    BEQ notrig
    LDA #$1A           ; green
    STA $14
notrig:
    LDA #$3F
    STA $2006
    LDA #$00
    STA $2006
    LDA $14
    STA $2007

    ; A held: count up the "save" byte in battery RAM (+1 per frame) and mark $6001
    LDA $10
    AND #$80
    BEQ nota
    INC $6000
    LDA #$5A
    STA $6001
nota:
    ; scroll 1 pixel per frame (counter in zero page $12)
    INC $12
    LDA #$80
    STA $2000
    LDA $12
    STA $2005
    LDA #0
    STA $2005
    PLA
    RTI

irq:
    RTI

palette:
    .byte $12, $30, $27, $0F,  $12, $00, $10, $20,  $12, $00, $10, $20,  $12, $00, $10, $20
    .byte $12, $00, $10, $20,  $12, $00, $10, $20,  $12, $00, $10, $20,  $12, $00, $10, $20
"""


def build():
    code, labels = assemble(PROGRAM.strip().splitlines(), 0xC000)
    prg = bytearray([0xFF] * 0x4000)
    prg[: len(code)] = code
    # vectors at $FFFA: NMI, RESET, IRQ
    for i, name in enumerate(("nmi", "reset", "irq")):
        v = labels[name]
        prg[0x3FFA + 2 * i] = v & 0xFF
        prg[0x3FFB + 2 * i] = v >> 8
    assert labels["nmi"] == 0xC0E0
    # the blue backdrop operand that the ROM-cheat test patches
    blue = 0xC0E0 + (code[0xE0:].index(bytes([0xA9, 0x12])) + 1)
    assert prg[blue - 0xC000] == 0x12, hex(blue)

    chr_rom = bytearray(0x2000)
    # tile 1: solid colour 1 (plane 0 all ones)
    for r in range(8):
        chr_rom[16 + r] = 0xFF
    # tile 2: checkerboard of colour 3 and colour 0
    for r in range(8):
        v = 0xAA if r % 2 == 0 else 0x55
        chr_rom[32 + r] = v
        chr_rom[32 + 8 + r] = v

    header = bytearray(b"NES\x1a")
    header += bytes([1, 1, 0x02, 0x00])   # 1x16 KB PRG, 1x8 KB CHR, battery, mapper 0, horizontal
    header += bytes(8)
    return bytes(header + prg + chr_rom), blue


if __name__ == "__main__":
    rom, blue = build()
    here = os.path.dirname(os.path.abspath(__file__))
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "..", "..", "app", "src", "main", "assets",
                                                              "testrom", "den_test_pattern.nes")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "wb") as f:
        f.write(rom)
    print(f"wrote {out} ({len(rom)} bytes); blue backdrop operand at ${blue:04X}")
