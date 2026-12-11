package com.sqmusicplus.v3.plug.apple.temari;

// 由 amdl 的 rounds_gen.go 机械转译（https://github.com/zhaarey/apple-music-downloader, MIT）。
// 原文件注释：Code generated from Temari crate/src/rounds_gen.rs (v0.5.1). DO NOT EDIT.
// 所有运算都是 32 位环绕（Java int 语义 + >>> 逻辑右移），与 Go uint32 等价。
@SuppressWarnings("all")
final class TemariRounds {

    private TemariRounds() {
    }

    static int min(int... v) {
        int m = v[0];
        for (int x : v) {
            if (x < m) {
                m = x;
            }
        }
        return m;
    }

    static Round1MidOut round1Mid(CtxTables ctx, int[] st, byte[] ct, int rdi, int rsi, int rcx, int rax) {
        int rdi_2 = rdi;
        int rcx_4 = (CtxTables.ctxb(ctx.s12000, rcx) ^ 77);
        int rax_3 = (rax ^ 77);
        int rcx_8 = (rcx_4 << 16);
        int rax_7 = ((((rax_3 << 8) ^ 0x80004300) + 0x2EFF0000) ^ 0xAEFF4300);
        int r10_3 = (int)(ctx.c14573);
        int rax_10 = (CtxTables.ctxb(ctx.s16768, (ct[((rsi&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[304] = rax_10;
        int rax_11 = (rax_10 & 255);
        int rsi_8 = ((rdi_2 | 9) ^ 0x1EB2C6B4);
        st[344] = rsi_8;
        int rbx_4 = (CtxTables.ctxb(ctx.s16768, (ct[((rsi_8&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[360] = rbx_4;
        int rsi_10 = (rbx_4 & 255);
        int rdx_17 = (rax_7 | rcx_8);
        int rax_15 = (rax_11 << 16);
        int rsi_14 = (rsi_10 << 8);
        int rcx_24 = (rsi_14 | rax_15);
        int rax_24 = ((rdi_2 | 10) ^ 0x1EB2C6B4);
        st[424] = rax_24;
        int rax_27 = (CtxTables.ctxb(ctx.s16768, (ct[((rax_24&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[368] = rax_27;
        int rax_28 = (rax_27 & 255);
        int rax_32 = (rax_28 | rcx_24);
        int rcx_32 = (CtxTables.ctxb(ctx.s12000, st[1280]) ^ 77);
        int rcx_36 = (rcx_32 | rdx_17);
        int rax_36 = (rax_32 << 8);
        int rcx_40 = (rcx_36 << 8);
        int rdx_31 = ((rdi_2 | 11) ^ 0x1EB2C6B4);
        st[416] = rdx_31;
        int rdx_34 = (CtxTables.ctxb(ctx.s16768, (ct[((rdx_31&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[384] = rdx_34;
        int rsi_22 = (rdx_34 & 255);
        st[144] = rsi_22;
        int rdx_41 = (rsi_22 | rax_36);
        int rdx_43 = CtxTables.ctxb(ctx.s12000, st[1320]);
        st[72] = rdx_43;
        int rdx_44 = (rdx_43 ^ 77);
        int rdx_48 = (rdx_44 | rcx_40);
        int rdx_51 = ((rdx_48 ^ 0x49058B58) ^ (rdx_41 ^ 0x3AD4AE12));
        st[80] = rdx_51;
        st[600] = ((rdx_51 >>> 8) & 255);
        st[536] = rdx_51;
        int rax_49 = ((rdi_2 | 6) ^ 0x1EB2C6B0);
        int rax_52 = ((rdi_2 | 3) ^ 0x1EB2C6B4);
        int rax_55 = ((rdi_2 | 14) ^ 0x1EB2C6B0);
        int rax_58 = ((rdi_2 | 5) ^ 0x1EB2C6B0);
        st[176] = (((rax_58 ^ 0x97A344B0) + 0x685CBB4D) + 0x17A344B2);
        int rax_63 = ((rdi_2 | 13) ^ 0x1EB2C6B0);
        int rax_66 = ((rdi_2 | 15) ^ 0x1EB2C6B0);
        int rax_69 = (CtxTables.ctxb(ctx.s12000, st[776]) ^ 77);
        int rcx_70 = ((rdi_2 | 12) ^ 0x1EB2C6B0);
        st[448] = rcx_70;
        int rcx_73 = (CtxTables.ctxb(ctx.s16768, (ct[((rcx_70&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[1088] = rcx_73;
        int rcx_74 = (rcx_73 & 255);
        int rdx_58 = (CtxTables.ctxb(ctx.s12000, st[1672]) ^ 77);
        int rdi_7 = ((((rax_63 ^ 0xBDE122A2) + 0x421EDD5B) + 0x3DE122A4) ^ 0x3DE122A3);
        st[440] = rdi_7;
        int rbx_6 = (CtxTables.ctxb(ctx.s16768, (ct[((rdi_7&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[584] = rbx_6;
        int rsi_30 = (rbx_6 & 255);
        int rcx_78 = (rcx_74 << 16);
        int rsi_34 = (rsi_30 << 8);
        int rax_73 = (rax_69 << 16);
        int rdx_62 = (rdx_58 << 8);
        int rdx_66 = (rdx_62 | rax_73);
        int rsi_38 = (rsi_34 | rcx_78);
        int rax_85 = (CtxTables.ctxb(ctx.s12000, st[1312]) ^ 77);
        int rax_89 = (rax_85 | rdx_66);
        int r14_5 = ((rdi_2 | 4) ^ 0x1EB2C6B0);
        st[408] = r14_5;
        int rdx_71 = (rdi_2 ^ 0x1EB2C6B4);
        st[120] = rdx_71;
        int rsi_46 = ((rdi_2 | 7) ^ 0x1EB2C6B0);
        st[608] = rsi_46;
        int r15_5 = ((((rax_52 ^ 0xB8663664) + 0x4799C999) + 0x38663666) ^ 0x38663665);
        st[528] = r15_5;
        int r11_5 = ((rdi_2 | 1) ^ 0x1EB2C6B4);
        st[560] = r11_5;
        int r13_5 = rax_49;
        st[432] = r13_5;
        st[152] = ((rdi_2 | 2) ^ 0x1EB2C6B4);
        int r9_5 = ((((rax_55 ^ 0x9CA0BC11) + 0x635F43DE) + 0x1CA0BC1A) ^ 0x1CA0BC19);
        st[696] = r9_5;
        st[96] = (CtxTables.ctxb(ctx.s16768, (ct[((rsi_46&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        int rdx_77 = (CtxTables.ctxb(ctx.s16768, (ct[((r13_5&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[552] = rdx_77;
        int r8_5 = (st[176] ^ 0x17A344B1);
        st[176] = r8_5;
        int r12_5 = ((((rax_66 ^ 0xF3042570) + 0xCFBDA83) + 0x73042577) ^ 0x73042576);
        st[736] = r12_5;
        st[88] = (CtxTables.ctxb(ctx.s16768, (ct[((rdx_71&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[336] = (CtxTables.ctxb(ctx.s16768, (ct[((r15_5&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        int r15_7 = (CtxTables.ctxb(ctx.s16768, (ct[((r14_5&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[568] = ((st[568] & 0xFFFFFF00) | (r15_7 & 255));
        st[104] = (CtxTables.ctxb(ctx.s16768, (ct[((r11_5&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        int rbx_12 = (CtxTables.ctxb(ctx.s16768, (ct[((r9_5&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[576] = rbx_12;
        int rdx_91 = (CtxTables.ctxb(ctx.s16768, (ct[((r8_5&4095)+(rsi&0xFFFFF000))] & 0xFF)) ^ r10_3);
        st[512] = rdx_91;
        st[112] = (CtxTables.ctxb(ctx.s16768, (int)(ct[((st[152]&4095)+(rsi&0xFFFFF000))])) ^ r10_3);
        int r10_4 = (r10_3 ^ CtxTables.ctxb(ctx.s16768, (ct[((r12_5&4095)+(rsi&0xFFFFF000))] & 0xFF)));
        st[672] = ((st[672] & 0xFFFFFF00) | (r10_4 & 255));
        int rdx_99 = (rbx_12 & 255);
        int rdx_103 = (rdx_99 | rsi_38);
        int rax_93 = (rax_89 << 8);
        int rcx_91 = CtxTables.ctxb(ctx.s12000, st[1096]);
        st[592] = rcx_91;
        int rcx_92 = (rcx_91 ^ 77);
        int rdx_107 = (rdx_103 << 8);
        int r14_6 = (r10_4 & 255);
        int rdi_31 = (r14_6 | rdx_107);
        int rcx_96 = (rcx_92 | rax_93);
        Round1MidOut _r = new Round1MidOut();
        _r.rax = ((rcx_96 ^ 0x122014A5) ^ (rdi_31 ^ 0x20D6500F));
        _r.r11 = r11_5;
        _r.r12 = r12_5;
        _r.r13 = rdx_77;
        _r.r15 = r15_7;
        _r.r8 = rdx_91;
        _r.r14 = r14_6;
        _r.rbx = rbx_12;
        _r.r10 = r10_4;
        _r.rcx = rcx_96;
        return _r;
    }

    static Round1TailOut round1Tail(CtxTables ctx, int[] st, int eax, int r13, int r15, int r8, int r14) {
        st[616] = ((eax >>> 8) & 255);
        int rax_5 = (CtxTables.ctxb(ctx.s12000, st[760]) ^ 77);
        int rcx_9 = (CtxTables.ctxb(ctx.s12000, st[1712]) ^ 77);
        int rdx_6 = (r15 & 255);
        int rax_9 = (rax_5 << 16);
        int rcx_13 = (rcx_9 << 8);
        int rcx_17 = (rcx_13 | rax_9);
        int rax_13 = (r8 & 255);
        int rdx_10 = (rdx_6 << 16);
        int rax_17 = (rax_13 << 8);
        int rax_21 = (rax_17 | rdx_10);
        int rdx_17 = (r13 & 255);
        int rdx_21 = (rdx_17 | rax_21);
        int rax_27 = (CtxTables.ctxb(ctx.s12000, st[1128]) ^ 77);
        int rax_31 = (rax_27 | rcx_17);
        int rax_35 = (rax_31 << 8);
        int r8_1 = CtxTables.ctxb(ctx.s12000, st[1288]);
        int rbx_4 = (r8_1 ^ 77);
        int rdx_25 = (rdx_21 << 8);
        int rbx_8 = (st[96] & 255);
        int rsi_11 = (rbx_8 | rdx_25);
        int rdi_37 = (rbx_4 | rax_35);
        int rax_44 = ((rdi_37 ^ 0x4DBBDEDE) ^ (rsi_11 ^ 0x6B7E3FC1));
        int rax_45 = (st[88] & 255);
        int rsi_15 = (CtxTables.ctxb(ctx.s12000, st[888]) ^ 77);
        int rdi_41 = (CtxTables.ctxb(ctx.s12000, st[1736]) ^ 77);
        int rdx_38 = (st[104] & 255);
        int rsi_19 = (rsi_15 << 16);
        int rdi_45 = (rdi_41 << 8);
        int rsi_26 = (rdi_45 | rsi_19);
        int rsi_29 = (CtxTables.ctxb(ctx.s12000, st[1304]) ^ 77);
        int rsi_33 = (rsi_29 | rsi_26);
        int rax_49 = (rax_45 << 16);
        int rdx_42 = (rdx_38 << 8);
        int rcx_58 = (rdx_42 | rax_49);
        int rcx_59 = (st[112] & 255);
        int rdx_49 = (rcx_59 | rcx_58);
        int rsi_37 = (rsi_33 << 8);
        int rcx_60 = st[1680];
        int r10_2 = CtxTables.ctxb(ctx.s12000, rcx_60);
        int rax_66 = (r10_2 ^ 77);
        int rax_70 = (rax_66 | rsi_37);
        int rdx_53 = (rdx_49 << 8);
        int r8_2 = (st[336] & 255);
        int rsi_51 = (r8_2 | rdx_53);
        int r12_5 = (((eax >>> 16) & 255) ^ 246);
        int rax_73 = ((rax_70 ^ 0x371DC5A0) ^ (rsi_51 ^ 0x53A29860));
        Round1TailOut _r = new Round1TailOut();
        _r.rdi = st[64];
        _r.rsi = ((rax_73 >>> 8) & 255);
        _r.rdx = rax_73;
        _r.rcx = rcx_60;
        _r.r8 = r8_2;
        _r.r9 = rax_44;
        _r.rax = ((rax_73 >>> 24) ^ 100);
        _r.rbx = (CtxTables.t4(ctx.t14672, (((rbx_8^r8_1)^77)&255)) ^ CtxTables.t4(ctx.t12272, (r12_5&255)));
        _r.r10 = r10_2;
        _r.r11 = eax;
        _r.r12 = r12_5;
        _r.r13 = rax_44;
        _r.r14 = r14;
        _r.r15 = ((rax_44 >>> 8) & 255);
        return _r;
    }

    static Round2Vars round2Sub6400(CtxTables ctx, int[] st, int a1, int a2, int a3, int a4, int a5, int a6, int v6, int v7, int v9, int v10, int v11, int v12, int v13, int v14) {
        int[] cp12 = new int[3];
        v14 = (CtxTables.t4(ctx.t19136, v6) ^ v7);
        int v15 = (((CtxTables.t4(ctx.t18080, (a2^93)) ^ CtxTables.t4(ctx.t12272, (((v11>>>16)&255)^197))) ^ st[1568]) ^ CtxTables.t4(ctx.t19136, (((st[536]>>>24)&255)^115)));
        int v16 = ((((CtxTables.t4(ctx.t18080, (v13^225)) ^ CtxTables.t4(ctx.t14672, (((v9^a5)&255)^77))) ^ CtxTables.t4(ctx.t19136, (((v10>>>24)&255)^50))) ^ st[1704]) ^ CtxTables.t4(ctx.t12272, (((st[80]>>>16)&255)^209)));
        st[656] = ((v16 >>> 8) & 255);
        st[80] = v16;
        int v17 = ((CtxTables.t4(ctx.t12272, (((a3>>>16)&255)^191)) ^ st[1552]) ^ CtxTables.t4(ctx.t19136, (((a6>>>24)&255)^38)));
        int v18 = (CtxTables.t4(ctx.t14672, (((st[592]^v12)&255)^77)) ^ v15);
        st[536] = (v18 & 255);
        st[592] = ((v18 >>> 8) & 255);
        // _ck(cp1) snapshot omitted
        int v19 = (CtxTables.ctxb(ctx.s12000, st[768]) ^ 77);
        int v20 = (v19 << 16);
        int v21a = (CtxTables.ctxb(ctx.s12000, st[1648]) ^ 77);
        int v21 = (v21a << 8);
        int v22 = (CtxTables.ctxb(ctx.s12000, st[1160]) ^ 77);
        int v23 = (v20 | v21);
        int v24 = (v23 | v22);
        int v25 = (v24 << 8);
        int v26 = (CtxTables.ctxb(ctx.s12000, st[1152]) ^ 77);
        int v27 = (v25 | v26);
        int v28 = (((v27 ^ 0x3F9C9A) ^ CtxTables.t4(ctx.t18080, (st[600]^37))) ^ v14);
        int v29 = (((((v27 ^ 0x8000001A) + 0x7FFFFF80) ^ (CtxTables.t4(ctx.t18080, (st[600]^37)) & 255)) ^ v14) & 255);
        int v30 = ((((((v27 ^ 0x80001C9A) + 0x7FFF8000) ^ (CtxTables.t4(ctx.t18080, (st[600]^37)) & 65535)) ^ v14) >>> 8) & 255);
        int v31 = ((CtxTables.t4(ctx.t14672, (((st[72]^st[144])&255)^77)) ^ CtxTables.t4(ctx.t18080, (st[616]^68))) ^ v17);
        st[72] = (v31 & 255);
        int v32 = ((((CtxTables.t4(ctx.t18080, (v30^227)) ^ CtxTables.t4(ctx.t12272, (((v31>>>16)&255)^223))) ^ CtxTables.t4(ctx.t14672, ((v16&255)^14))) ^ st[1760]) ^ CtxTables.t4(ctx.t19136, (((v18>>>24)&255)^84)));
        int v33 = (((CtxTables.t4(ctx.t18080, (((v31>>>8)&255)^89)) ^ CtxTables.t4(ctx.t19136, (((v16>>>24)&255)^58))) ^ st[1560]) ^ CtxTables.t4(ctx.t12272, (((v18>>>16)&255)^85)));
        int v34 = v32;
        st[144] = (v32 & 255);
        int v35 = ((v32 >>> 8) & 255);
        st[648] = v32;
        int v36 = (CtxTables.t4(ctx.t14672, (v29^40)) ^ v33);
        st[616] = (v36 & 255);
        // _ck(cp2) snapshot omitted
        int v37 = (((CtxTables.t4(ctx.t18080, (st[656]^143)) ^ CtxTables.t4(ctx.t12272, (((v28>>>16)&255)^41))) ^ st[1720]) ^ CtxTables.t4(ctx.t19136, (((v31>>>24)&255)^23)));
        int v38 = (CtxTables.ctxb(ctx.s12000, st[704]) ^ 77);
        int v39 = (CtxTables.ctxb(ctx.s12000, st[1688]) ^ 77);
        int v40 = (v38 << 16);
        int v41 = (v39 << 8);
        int v42 = (v40 | v41);
        int v43a = (CtxTables.ctxb(ctx.s12000, st[1120]) ^ 77);
        int v43 = (v42 | ((((0xFFFFFFFE * (v43a & 76)) + v43a) + 0x29C4B64C) ^ 0x29C4B64C));
        int Q44 = ((v43 << 8) ^ 0xB880D00);
        int v44 = ((Q44 ^ 0xB880D00) - (2 * (Q44 & 0x4017F000)));
        int v45 = (CtxTables.ctxb(ctx.s12000, st[1248]) ^ 77);
        int v46 = (((v44 + 0x4017F083) ^ 0x4017F083) | v45);
        int v47 = (CtxTables.t4(ctx.t14672, (st[536]^101)) ^ v37);
        int v48 = ((((CtxTables.t4(ctx.t12272, (((st[80]>>>16)&255)^188)) ^ CtxTables.t4(ctx.t19136, (((v28>>>24)&255)^107))) ^ CtxTables.t4(ctx.t18080, (st[592]^203))) ^ CtxTables.t4(ctx.t14672, (st[72]^245))) ^ (v46 ^ 0x4B35704F));
        int v49 = (v48 & 255);
        int v50 = ((v48 >>> 8) & 255);
        int v51 = ((v48 >>> 16) & 255);
        st[72] = ((CtxTables.t4(ctx.t18080, (((v36>>>8)&255)^132)) ^ st[1632]) ^ CtxTables.t4(ctx.t19136, (((v47>>>24)&255)^91)));
        // _ck(cp3) snapshot omitted
        int v52 = (CtxTables.ctxb(ctx.s12000, st[880]) ^ 77);
        int v53 = (CtxTables.ctxb(ctx.s12000, st[1752]) ^ 77);
        int v54 = (v52 << 16);
        int v55 = (v53 << 8);
        int v56 = (v54 | v55);
        int v57a = (CtxTables.ctxb(ctx.s12000, st[1136]) ^ 77);
        int v57 = (v56 | v57a);
        int v58 = (v57 << 8);
        int v59a = (CtxTables.ctxb(ctx.s12000, st[1256]) ^ 77);
        int v59 = (v58 | v59a);
        int v60 = (v59 ^ 0xE982105);
        int v61 = (((((v47 & 255) ^ 86) - (2 * (v47 & 41))) + 0x4A3D1A29) ^ 0x8E581820);
        int v62 = (((CtxTables.t4(ctx.t12272, (((v36>>>16)&255)^4)) ^ v60) ^ CtxTables.t4(ctx.t19136, (((v48>>>24)&255)^32))) ^ CtxTables.t4(ctx.t14672, (((v61^0x4210285)+0x3024400)^0xC34644A7)));
        int v63 = ((v47 >>> 8) & 255);
        int v64 = ((CtxTables.t4(ctx.t19136, (((v34>>>24)&255)^84)) ^ st[1416]) ^ CtxTables.t4(ctx.t12272, (((v47>>>16)&255)^209)));
        int v65 = (CtxTables.t4(ctx.t18080, (v35^13)) ^ v62);
        int v66 = (v65 & 255);
        st[600] = ((v65 >>> 8) & 255);
        v35 = ((v35 & 0xFFFF00FF) | (((v65 >>> 16) & 255) << 16));
        int v67 = ((((CtxTables.t4(ctx.t14672, (v49^253)) ^ CtxTables.t4(ctx.t12272, (((st[648]>>>16)&255)^239))) ^ CtxTables.t4(ctx.t19136, (((v36>>>24)&255)^60))) ^ st[1384]) ^ CtxTables.t4(ctx.t18080, (v63^216)));
        int v68 = (CtxTables.ctxb(ctx.s12000, st[1728]) ^ 77);
        int v69a = (CtxTables.ctxb(ctx.s12000, st[688]) ^ 77);
        int v69 = (v69a << 16);
        int v70 = (v68 << 8);
        int v71 = (v69 | v70);
        int v72 = (v71 ^ 0xD752362);
        int v73 = (CtxTables.ctxb(ctx.s12000, st[1104]) ^ 77);
        int v74 = ((v72 ^ 0xD752362) | v73);
        int v75 = (v74 << 8);
        int v76a = (CtxTables.ctxb(ctx.s12000, st[1144]) ^ 77);
        int v76 = (v75 | v76a);
        int v77 = ((CtxTables.t4(ctx.t14672, (st[616]^50)) ^ CtxTables.t4(ctx.t18080, (v50^15))) ^ v64);
        int v78 = ((CtxTables.t4(ctx.t14672, (st[144]^178)) ^ CtxTables.t4(ctx.t12272, (v51^35))) ^ st[72]);
        int v79 = ((((CtxTables.t4(ctx.t18080, (((v77>>>8)&255)^147)) ^ (v76 ^ 0x767BE3DA)) ^ CtxTables.t4(ctx.t14672, ((v78&255)^80))) ^ CtxTables.t4(ctx.t19136, (((v65>>>24)&255)^101))) ^ CtxTables.t4(ctx.t12272, (((v67>>>16)&255)^42)));
        int v80 = (v77 & 255);
        int v81 = v77;
        int v82 = (((CtxTables.t4(ctx.t18080, (((v78>>>8)&255)^139)) ^ CtxTables.t4(ctx.t12272, (((v77>>>16)&255)^136))) ^ st[1512]) ^ CtxTables.t4(ctx.t19136, (((v67>>>24)&255)^73)));
        int v83 = ((CtxTables.t4(ctx.t19136, (((v78>>>24)&255)^110)) ^ st[1536]) ^ CtxTables.t4(ctx.t12272, (((v35>>>16)&255)^142)));
        st[680] = v79;
        st[536] = (v79 & 255);
        st[72] = ((v79 >>> 8) & 255);
        st[80] = v79;
        int v84 = (CtxTables.t4(ctx.t18080, (((v67>>>8)&255)^237)) ^ v83);
        int v85 = (CtxTables.t4(ctx.t14672, (v66^183)) ^ v82);
        int v86 = ((v78 >>> 16) & 255);
        int v87 = (((CtxTables.t4(ctx.t14672, ((v67&255)^111)) ^ CtxTables.t4(ctx.t19136, (((v81>>>24)&255)^83))) ^ st[1480]) ^ CtxTables.t4(ctx.t18080, (st[600]^94)));
        int v88 = ((v85 >>> 16) & 255);
        st[720] = (v85 & 255);
        st[624] = ((v85 >>> 8) & 255);
        st[144] = v85;
        int v89 = (CtxTables.t4(ctx.t14672, (v80^13)) ^ v84);
        int v90 = (CtxTables.t4(ctx.t12272, (v86^250)) ^ v87);
        st[616] = (v90 & 255);
        st[648] = ((v90 >>> 8) & 255);
        int v91 = v89;
        st[640] = (v89 & 255);
        st[656] = ((v89 >>> 8) & 255);
        // _ck(cp4) snapshot omitted
        int v92 = (CtxTables.ctxb(ctx.s12000, st[1664]) ^ 77);
        int v93a = (CtxTables.ctxb(ctx.s12000, st[848]) ^ 77);
        int v93 = (v93a << 16);
        int v94 = (v92 << 8);
        int v85lo = (CtxTables.ctxb(ctx.s12000, st[976]) ^ 77);
        v85lo = ((v85lo ^ 107) - 107);
        int v95 = (v93 | v94);
        int v96 = (v95 ^ 0x71554D0C);
        int v97 = (CtxTables.ctxb(ctx.s12000, st[832]) ^ 77);
        int v98 = ((v96 ^ 0x71554D0C) | v97);
        int v99 = (v98 << 8);
        int v100a = (CtxTables.ctxb(ctx.s12000, st[744]) ^ 77);
        int v100 = (v99 | v100a);
        int v101 = CtxTables.t4(ctx.t12272, (((v89 >>> 16) & 255) ^ 117));
        int v102 = (v101 & 1);
        int v103 = ((2 * v102) ^ 2);
        int v104 = (0x2C2A63E0 - (v103 + v102));
        int X = CtxTables.ctxb(ctx.s12000, st[968]);
        st[600] = (((((X >>> 7) | (2 * (X ^ 77))) >>> 1) | ((((X >>> 7) | (2 * (X ^ 77))) & 1) << 7)) & 255);
        st[592] = (v85lo << 16);
        // _ck(cp5) snapshot omitted
        v85 = ((st[80] >>> 24) & 255);
        int v105 = ((st[680] >>> 16) & 65535);
        st[144] = (((st[144] >>> 24) & 255) ^ 84);
        st[80] = (v85 ^ 29);
        st[72] = (st[72] ^ 156);
        st[680] = (((v90 >>> 16) & 255) ^ 19);
        int v106 = (((v91 >>> 24) & 255) ^ 30);
        int v107 = ((st[1592] ^ CtxTables.t4(ctx.t19136, (((v90>>>24)&255)^44))) ^ 0x4CAEE99A);
        int v108 = ((v101 & 0xFFFFFFFE) ^ 0xCFDCCC9D);
        int v109 = (v107 & ((v103 + v102) - 1));
        int v110 = ((v103 + v102) + 0x2C2A63DE);
        if (v109 != (2 * (v109 & 0x700AC381))) {
        v110 = v104;
        }
        int v111 = (((CtxTables.t4(ctx.t18080, (st[624]^93)) ^ CtxTables.t4(ctx.t19136, v106)) ^ st[1544]) ^ CtxTables.t4(ctx.t12272, ((v105&255)^109)));
        int v112 = (((CtxTables.t4(ctx.t14672, (st[640]^178)) ^ (v100 ^ 0x5E27D07A)) ^ CtxTables.t4(ctx.t19136, st[80])) ^ CtxTables.t4(ctx.t12272, (v88^141)));
        int v113 = ((((((v110 + v107) + 0x3C672974) - (((2 * (v107 + v110)) - 0x5854C7BE) & 0xD1231AA6)) ^ (v108 ^ 0xC11E0ED5)) ^ CtxTables.t4(ctx.t18080, st[72])) ^ CtxTables.t4(ctx.t14672, (st[720]^172)));
        st[80] = ((v113 >>> 8) & 255);
        // _ck(cp6) snapshot omitted
        int v114 = v113;
        int v115 = (CtxTables.t4(ctx.t18080, (st[648]^176)) ^ v112);
        int v116 = (CtxTables.t4(ctx.t14672, (st[616]^25)) ^ v111);
        int v117 = ((CtxTables.t4(ctx.t12272, st[680]) ^ st[1368]) ^ CtxTables.t4(ctx.t19136, st[144]));
        int v118 = (v116 & 255);
        st[72] = v116;
        st[648] = ((v116 >>> 8) & 255);
        int v119 = ((CtxTables.t4(ctx.t18080, (st[656]^123)) ^ CtxTables.t4(ctx.t14672, (st[536]^104))) ^ v117);
        st[656] = ((v115 >>> 8) & 255);
        // _ck(cp7) snapshot omitted
        int v120 = v115;
        int v121 = (((CtxTables.t4(ctx.t14672, ((v113&255)^206)) ^ CtxTables.t4(ctx.t12272, (((v115>>>16)&255)^49))) ^ CtxTables.t4(ctx.t18080, (((v119>>>8)&255)^162))) ^ (st[1432] ^ CtxTables.t4(ctx.t19136, (((v116>>>24)&255)^91))));
        int v122 = ((CtxTables.t4(ctx.t19136, (((v119>>>24)&255)^15)) ^ st[1392]) ^ CtxTables.t4(ctx.t12272, (((v113>>>16)&255)^14)));
        st[144] = v121;
        int v123 = (v121 & 255);
        int v124 = ((v121 >>> 8) & 255);
        st[616] = v121;
        int v125 = ((CtxTables.t4(ctx.t14672, ((v115&255)^200)) ^ CtxTables.t4(ctx.t18080, (st[648]^147))) ^ v122);
        st[536] = (v125 & 255);
        // _ck(cp8) snapshot omitted
        int v126 = ((v125 >>> 16) & 255);
        st[680] = ((v125 >>> 8) & 255);
        int v127 = v125;
        v121 = (CtxTables.ctxb(ctx.s12000, st[1640]) ^ 77);
        int v128 = ((st[592] + 0x1F6B0000) ^ 0x1F6B0000);
        v121 = ((((v121 << 8) ^ 0xFFFFC400) - 0x78930000) ^ 0x876CC400);
        int v129 = (CtxTables.ctxb(ctx.s12000, st[784]) ^ 77);
        v121 = ((((v128 ^ 0xCC30000) + 41497) ^ 0xCC3A219) | (((v121 ^ 0x773AB600) + 137) ^ 0x773AB689));
        int v130 = (v121 | v129);
        int v131 = (v130 << 8);
        int v132a = (CtxTables.ctxb(ctx.s12000, st[1048]) ^ 77);
        int v132 = (v131 | v132a);
        int v133 = (((((v132 ^ 0x73A6AD9D) ^ CtxTables.t4(ctx.t12272, (((v119>>>16)&255)^68))) ^ CtxTables.t4(ctx.t19136, (((v120>>>24)&255)^53))) ^ CtxTables.t4(ctx.t14672, (v118^53))) ^ CtxTables.t4(ctx.t18080, (st[80]^195)));
        st[640] = ((v133 >>> 8) & 255);
        // _ck(cp9) snapshot omitted
        int v134 = ((((CtxTables.t4(ctx.t19136, (((v114>>>24)&255)^107)) ^ CtxTables.t4(ctx.t18080, (st[656]^175))) ^ CtxTables.t4(ctx.t12272, (((st[72]>>>16)&255)^23))) ^ st[1624]) ^ CtxTables.t4(ctx.t14672, ((v119&255)^157)));
        int v135 = ((CtxTables.t4(ctx.t14672, ((v133&255)^47)) ^ CtxTables.t4(ctx.t19136, (((v127>>>24)&255)^58))) ^ CtxTables.t4(ctx.t18080, (v124^22)));
        st[656] = v135;
        v121 = CtxTables.t4(ctx.t12272, (((v134 >>> 16) & 255) ^ 223));
        st[592] = v121;
        int v136 = ((v121 ^ st[1528]) ^ v135);
        st[72] = v136;
        st[648] = (v136 & 255);
        st[728] = ((v136 >>> 8) & 255);
        st[720] = v136;
        // _ck(cp10) snapshot omitted
        v121 = (CtxTables.ctxb(ctx.s12000, st[856]) ^ 77);
        int v137 = (CtxTables.ctxb(ctx.s12000, st[1656]) ^ 77);
        v121 = ((((v121 << 16) ^ 0x80B20000) + 0x52000000) ^ 0xD2B20000);
        int v138 = (v137 << 8);
        int v139 = ((((v121 ^ 0x18F10000) + 23783) ^ 0x18F15CE7) | v138);
        v121 = (v139 ^ 0x3DB103D);
        int v140 = (CtxTables.ctxb(ctx.s12000, st[864]) ^ 77);
        int v141 = ((v121 ^ 0x3DB103D) | v140);
        int v142 = (v141 << 8);
        v121 = (v142 ^ 0x57F73C23);
        int v143 = (CtxTables.ctxb(ctx.s12000, st[808]) ^ 77);
        int v144 = ((v121 ^ 0x57F73C23) | v143);
        int v145 = (((CtxTables.t4(ctx.t12272, (v126^118)) ^ CtxTables.t4(ctx.t18080, (((v134>>>8)&255)^109))) ^ CtxTables.t4(ctx.t19136, (((v133>>>24)&255)^24))) ^ CtxTables.t4(ctx.t14672, (v123^108)));
        st[752] = v145;
        v121 = (v145 ^ (v144 ^ 0x6F83A9D4));
        st[816] = v121;
        st[624] = ((v145 ^ ((v144 ^ 0x80000054) + 0x7FFFFF80)) & 255);
        st[792] = (((v145 ^ ((v144 ^ 0x800029D4) + 0x7FFF8000)) >>> 8) & 255);
        st[80] = v121;
        // _ck(cp11) snapshot omitted
        int v146 = CtxTables.t4(ctx.t18080, (st[680] ^ 155));
        int v147 = CtxTables.t4(ctx.t18080, (st[640] ^ 210));
        v121 = (((((st[600] & 255) - (2 * (st[600] & 249))) << 16) + 0x70F90000) ^ 0x70F90000);
        int v148a = (CtxTables.ctxb(ctx.s12000, st[1768]) ^ 77);
        int v148 = (v148a << 8);
        int v149 = ((((v121 ^ 0x3990000) + 9254) ^ 0x3992426) | v148);
        v121 = (v149 ^ 0x6F03DB72);
        int v150 = (CtxTables.ctxb(ctx.s12000, st[800]) ^ 77);
        int v151 = ((v121 ^ 0x6F03DB72) | v150);
        int v152 = (((CtxTables.ctxb(ctx.s12000, st[920]) ^ 77) ^ 94) - 94);
        int v153 = (CtxTables.ctxb(ctx.s12000, st[1056]) ^ 77);
        int v154 = ((v153 ^ 136) - 136);
        int v155 = (CtxTables.t4(ctx.t19136, (((v134>>>24)&255)^24)) ^ CtxTables.t4(ctx.t12272, (((st[144]>>>16)&255)^191)));
        int v156 = ((CtxTables.t4(ctx.t12272, (((v133>>>16)&255)^176)) ^ CtxTables.t4(ctx.t19136, (((st[616]>>>24)&255)^7))) ^ CtxTables.t4(ctx.t14672, ((v134&255)^128)));
        int v157 = ((v147 & 0xFBFFFFFF) ^ 0x436721C0);
        int v158 = ((v146 ^ st[1360]) ^ v156);
        st[144] = v158;
        int v159 = ((v146 ^ st[1456]) ^ v156);
        v121 = ((v147 ^ st[1440]) ^ v155);
        int v160 = (v147 & 0x4000000);
        int v161 = (st[1408] ^ v155);
        int v162 = ((((v160 ^ 0xDF7FF7FF) + (2 * v160)) + 0x20800801) & (v161 ^ 0x40000000));
        st[600] = (v152 << 16);
        int v163 = (st[536] ^ 254);
        st[872] = (v154 << 16);
        int v164 = (v151 << 8);
        int v165 = CtxTables.t4(ctx.t14672, v163);
        st[616] = v165;
        int v166 = ((st[720] >>> 16) & 65535);
        st[72] = (((st[72] >>> 24) & 255) ^ 17);
        int v167 = (v165 ^ v121);
        st[824] = (((v158 >>> 24) & 255) ^ 30);
        int v168 = (v157 ^ 0x12A7AD0E);
        st[80] = (st[80] >>> 16);
        st[944] = ((st[144] >>> 16) & 65535);
        boolean v169 = (v162 == (2 * (v162 & 0x24000000)));
        int v170 = (((v160 ^ 0xDF7FF7FF) + (2 * v160)) + 0x27C9EFA8);
        if (!v169) {
        v170 = (0xE6C9DFA6 - ((v160 ^ 0xDF7FF7FF) + (2 * v160)));
        }
        st[640] = v159;
        st[536] = (v159 & 255);
        st[912] = ((v159 >>> 8) & 255);
        int v171 = ((((((v161 ^ 0x439AFBDB) + v170) + 0x42028BA7) - (((2 * ((v161 ^ 0x439AFBDB) + v170)) - 0xE93CF4E) & 0x9298E69C)) ^ st[616]) ^ (v168 ^ 0xAE437DE));
        st[720] = (((((((v161 ^ 219) + v170) - 89) - (((2 * ((v161 ^ 219) + v170)) - 78) & 156)) ^ (st[616] & 255)) ^ ((v168 ^ 0x8400005E) + 0x7BFFFF80)) & 255);
        st[664] = v167;
        st[616] = ((v167 >>> 8) & 255);
        int v172 = st[144];
        int v173 = (((CtxTables.t4(ctx.t18080, (((v171>>>8)&255)^138)) ^ CtxTables.t4(ctx.t19136, (((st[816]>>>24)&255)^4))) ^ CtxTables.t4(ctx.t12272, ((v166&255)^245))) ^ CtxTables.t4(ctx.t14672, ((v172&255)^58)));
        st[816] = ((v172 >>> 8) & 255);
        int v174 = (CtxTables.ctxb(ctx.s12000, st[904]) ^ 77);
        int v175 = (v164 | v174);
        int v176 = (st[752] ^ (v175 ^ 0x520EDFF7));
        st[752] = v176;
        st[960] = (v176 & 255);
        st[680] = v176;
        st[952] = ((v176 >>> 8) & 255);
        st[144] = ((CtxTables.t4(ctx.t18080, (st[728]^23)) ^ st[1576]) ^ CtxTables.t4(ctx.t19136, st[824]));
        cp12 = new int[]{st[72], st[592], st[656]};
        int v177 = (CtxTables.ctxb(ctx.s12000, st[1784]) ^ 77);
        int v178 = ((st[872] + 0x3880000) ^ 0x3880000);
        int v179 = (v177 << 8);
        int v180 = ((((v178 ^ 0x2F6F0000) + 5653) ^ 0x2F6F1615) | v179);
        int v181 = (CtxTables.ctxb(ctx.s12000, st[1168]) ^ 77);
        int v182 = (v180 | v181);
        int v183 = (v182 << 8);
        int v184 = (v183 ^ 0x4146DE9D);
        int v185 = (CtxTables.ctxb(ctx.s12000, st[1064]) ^ 77);
        int v186 = ((v184 ^ 0x4146DE9D) | v185);
        int v187 = ((v186 ^ 0x176239CE) ^ v173);
        int v188 = (((CtxTables.t4(ctx.t19136, (((v171>>>24)&255)^48)) ^ CtxTables.t4(ctx.t12272, ((st[944]&255)^221))) ^ st[1328]) ^ CtxTables.t4(ctx.t18080, (st[792]^214)));
        st[592] = v187;
        st[72] = ((v187 >>> 8) & 255);
        st[656] = v187;
        int v189 = (CtxTables.t4(ctx.t14672, (st[648]^220)) ^ v188);
        st[648] = (v189 & 255);
        st[728] = ((v189 >>> 8) & 255);
        Round2Vars _r = new Round2Vars();
        _r.cp12 = cp12;
        _r.v171 = v171;
        _r.v187 = v187;
        _r.v189 = v189;
        return _r;
    }

    static void round3Sub8000(CtxTables ctx, int[] st, int a2, int a3, int a4, int a5, int a6, int v6, int v8, int v9, int v10, int v11, int v12, byte[] out16) {
        int v13 = (CtxTables.t4(ctx.t14672, (a2^102)) ^ v9);
        int v14 = (CtxTables.t4(ctx.t14672, (st[960]^69)) ^ v6);
        st[624] = v14;
        st[960] = (v14 & 255);
        int v15 = v14;
        st[912] = ((v14 >>> 8) & 255);
        int v16 = (CtxTables.t4(ctx.t18080, (st[816]^193)) ^ v13);
        int v17 = ((((CtxTables.t4(ctx.t18080, (st[952]^160)) ^ CtxTables.t4(ctx.t12272, (((a6>>>16)&255)^57))) ^ CtxTables.t4(ctx.t19136, (((st[664]>>>24)&255)^94))) ^ st[1448]) ^ CtxTables.t4(ctx.t14672, (a4^147)));
        int v18 = ((CtxTables.t4(ctx.t12272, ((st[80]&255)^149)) ^ CtxTables.t4(ctx.t14672, (st[720]^223))) ^ st[144]);
        st[144] = v18;
        int v19 = (((CtxTables.t4(ctx.t18080, (st[72]^70)) ^ CtxTables.t4(ctx.t12272, (((v18>>>16)&255)^117))) ^ st[216]) ^ CtxTables.t4(ctx.t19136, (((a3>>>24)&255)^84)));
        int v20 = ((((CtxTables.t4(ctx.t18080, (((st[144]>>>8)&255)^173)) ^ CtxTables.t4(ctx.t14672, (v10^124))) ^ CtxTables.t4(ctx.t19136, (((v16>>>24)&255)^21))) ^ st[200]) ^ CtxTables.t4(ctx.t12272, (((v12>>>16)&255)^196)));
        int v21 = ((CtxTables.t4(ctx.t12272, (((st[752]>>>16)&255)^24)) ^ CtxTables.t4(ctx.t19136, (((st[640]>>>24)&255)^47))) ^ v11);
        st[80] = v21;
        st[640] = (v21 & 255);
        int v22 = ((v21 >>> 8) & 255);
        int v23 = v21;
        st[664] = v16;
        int v24 = (v16 & 255);
        st[720] = ((v16 >>> 8) & 255);
        int v25 = (CtxTables.ctxb(ctx.s12000, st[1000]) ^ 77);
        int v26 = (CtxTables.ctxb(ctx.s12000, st[1776]) ^ 77);
        int v27 = (v25 << 16);
        int v28 = (v26 << 8);
        int v29 = (v27 | v28);
        int v30e = (CtxTables.ctxb(ctx.s12000, st[1264]) ^ 77);
        int v30 = (v29 | ((((0xFFFFFFFE * (v30e & 99)) + v30e) + 0x11604A63) ^ 0x11604A63));
        int v31 = (v30 << 8);
        int v32 = (CtxTables.ctxb(ctx.s12000, st[1272]) ^ 77);
        int v33 = (v31 | v32);
        int v34 = (((((v33 ^ 0x60E5E5A6) ^ CtxTables.t4(ctx.t12272, (v8^132))) ^ CtxTables.t4(ctx.t19136, (((st[680]>>>24)&255)^57))) ^ CtxTables.t4(ctx.t14672, (st[536]^79))) ^ CtxTables.t4(ctx.t18080, (st[616]^164)));
        int inner = (((((((v33 ^ 0x80000026) + 0x7FFFFF80) & 255) ^ (CtxTables.t4(ctx.t12272, (v8^132)) & 255)) ^ (CtxTables.t4(ctx.t19136, (((st[680]>>>24)&255)^57)) & 255)) ^ (CtxTables.t4(ctx.t14672, (st[536]^79)) & 255)) ^ (CtxTables.t4(ctx.t18080, (st[616]^164)) & 255));
        st[72] = ((((CtxTables.t4(ctx.t18080, ((v22&255)^181)) ^ CtxTables.t4(ctx.t12272, (((v17>>>16)&255)^215))) ^ CtxTables.t4(ctx.t14672, (inner^20))) ^ st[200]) ^ CtxTables.t4(ctx.t19136, (((v15>>>24)&255)^93)));
        int v35 = st[1424];
        int v36 = (st[144] & 255);
        int v37 = st[144];
        st[144] = (((CtxTables.t4(ctx.t18080, (st[912]^39)) ^ CtxTables.t4(ctx.t19136, (((v23>>>24)&255)^13))) ^ v35) ^ CtxTables.t4(ctx.t12272, (((v34>>>16)&255)^243)));
        int v38 = (CtxTables.t4(ctx.t18080, (((v34>>>8)&255)^154)) ^ CtxTables.t4(ctx.t14672, (st[960]^200)));
        int v39 = ((CtxTables.t4(ctx.t19136, (((v37>>>24)&255)^93)) ^ v35) ^ CtxTables.t4(ctx.t12272, (((st[656]>>>16)&255)^116)));
        int v40 = (v17 & 255);
        int v41 = ((v17 >>> 8) & 255);
        int v42 = v17;
        int v43 = ((st[600] - 0x26A20000) ^ 0xD95E0000);
        int v44_ = (CtxTables.ctxb(ctx.s12000, st[1800]) ^ 77);
        int v44 = (v44_ << 8);
        int v45 = ((((v43 ^ 0x134D0000) + 35148) ^ 0x134D894C) | v44);
        int v46 = (CtxTables.ctxb(ctx.s12000, st[1024]) ^ 77);
        int v47 = (v45 | v46);
        int v48 = (v47 << 8);
        int v49 = (v48 ^ 0x6750E07D);
        int v50 = (CtxTables.ctxb(ctx.s12000, st[896]) ^ 77);
        int v51 = ((v49 ^ 0x6750E07D) | v50);
        int v52 = (v51 ^ 0x66DF5819);
        int v53 = (((CtxTables.t4(ctx.t18080, (st[728]^124)) ^ v52) ^ CtxTables.t4(ctx.t14672, (v36^246))) ^ CtxTables.t4(ctx.t19136, (((st[592]>>>24)&255)^124)));
        int v54 = (((CtxTables.t4(ctx.t18080, (v41^251)) ^ CtxTables.t4(ctx.t12272, (((st[624]>>>16)&255)^239))) ^ CtxTables.t4(ctx.t19136, (((v34>>>24)&255)^11))) ^ v52);
        int v55 = ((st[216] ^ CtxTables.t4(ctx.t19136, (((v42>>>24)&255)^15))) ^ 0x46AEA1);
        int v56 = (CtxTables.t4(ctx.t12272, (((st[80]>>>16)&255)^112)) ^ 0x2F5CCE55);
        int v57 = (((v56 & v55) ^ 0x129E25A6) - 0x129E25A6);
        int v58 = (CtxTables.t4(ctx.t14672, (v40^56)) ^ st[144]);
        int P59 = ((((2 * v57) + 0x253C4B4C) ^ 0xDAC3B4B2) + 2);
        int v59 = (((((P59 ^ 0xFDFBDE6F) + v55) + v56) + 0x3F823735) + (2 * (P59 & 0xFDFBDE6E)));
        int v60 = (CtxTables.t4(ctx.t14672, (v24^191)) ^ v19);
        int v61 = ((CtxTables.t4(ctx.t14672, (st[648]^158)) ^ CtxTables.t4(ctx.t18080, (st[720]^151))) ^ v39);
        int v62 = (((v59 - (((2 * v59) + 0x503D4B8) & 0x2492A88C)) - 0x2B34C15E) ^ v38);
        int v63 = (CtxTables.t4(ctx.t12272, (((st[664]>>>16)&255)^163)) ^ v53);
        int v64 = (CtxTables.t4(ctx.t14672, (st[640]^40)) ^ v54);
        int v65 = ((st[72] ^ 0x4AB8AF80) + ((st[72] ^ v20) ^ 0x31D443C4));
        int v66 = ((((v65 ^ 0xFDB576FF) + (v20 ^ 0xB547507F)) + (2 * (v65 & 0xFDB576FF))) - 0x1E3DA80F);
        int v67 = v62;
        int A68 = ((v64 ^ 0xDC927AB) + ((v64 ^ v63) ^ 0x482D8CA3));
        int v68 = ((((A68 ^ 0x75B3FF42) + (v63 ^ 0xF236D854)) + (2 * (A68 & 0xF5B3FF42))) - 0x75B3FF41);
        int B69 = (((v61 ^ v58) ^ 0x686D45AE) + (v58 ^ 0x38F593ED));
        int v69 = ((((((B69 ^ 0xF7D6FDCF) + (v61 ^ 0xC70A6C12)) + (2 * (B69 & 0xF7D6FDCF))) + 0x8290232) ^ 0x5EFDFEBA) + (2 * (((((B69 ^ 0xF7D6FDCF) + (v61 ^ 0xC70A6C12)) + (2 * (B69 & 0xF7D6FDCF))) + 0x8290232) & 0xDEFDFEBA)));
        int v70 = (((0xAF45A39F * v66) - (((0x5E8B473E * v66) + 0x8D2991E) & 0x54603596)) - 0x116698A6);
        int C71 = (((v62 ^ v60) ^ 0xC81D1646) + (v62 ^ 0x304816C7));
        int v71 = (0xDDDB4679 * ((((C71 ^ 0x1FDE8EEB) + (v60 ^ 0xF2E4DD8A)) + (2 * (C71 & 0x1FDE8EEB))) - 0xD3EAF70));
        int v72 = ((v71 + (v70 ^ 0xD5CFE534)) - 0x240C5DBA);
        int v73 = (((0xA371574D * v69) - (((0x46E2AE9A * v69) + 0x7BDE581C) & 0xDE38E6A0)) - 0x52F460A2);
        int E74 = (v68 + 0x3AAE5BDF);
        int v74 = (v73 ^ (((0xC6DA4F7B * E74) - (((0x8DB49EF6 * E74) + 0x13F415B6) & 0x3498EBE4)) + 0x644680CD));
        int v75 = (v74 ^ v70);
        int Q76 = (((v74 ^ 0x755006A2) - v72) - 0x20026111);
        int v76 = ((Q76 ^ 0x7F97FBB7) + (2 * (Q76 & 0xFF97FBB7)));
        int R77 = (v73 ^ 0x6F1C7350);
        int v77 = ((v75 ^ ((R77 + 0x7FEE5ACB) - (v71 + (((2 * (R77 - v71)) + 0x813F954) & 0xF7C8BC42)))) ^ 0x24844248);
        int S78 = (v77 + (v75 ^ 0x5F601C69));
        int v78 = ((S78 ^ 0x5EAF75E7) + (2 * (S78 & 0xDEAF75E7)));
        int T79 = (v76 - v78);
        int v79 = ((T79 + 0x59ECC8E0) - (((2 * T79) - 0x41D10BA0) & 0xF5AA9D60));
        int v80 = (v64 ^ v79);
        int U = (v76 - v78);
        st[144] = ((v64 ^ ((U - 32) - (((2 * U) + 96) & 96))) & 255);
        st[536] = (((v64 ^ ((U - 14112) - (((2 * U) - 2976) & 40288))) >>> 8) & 255);
        st[80] = v80;
        int V81 = (v77 + (v79 ^ 0x852AB14F));
        int v81 = ((V81 + 0x42B5E6A3) - (((2 * V81) + 2) & 0x856BCD44));
        int W82 = (v77 + (v79 ^ 79));
        int v82 = ((v58 ^ ((W82 - 93) - (((2 * W82) + 2) & 68))) & 255);
        st[592] = (((v58 ^ v81) >>> 8) & 255);
        int v83 = (v58 ^ v81);
        int X84 = (((v72 - v76) + (v81 ^ 0x42B5E6A2)) - 0x6065A338);
        int v84 = (((v72 + (v81 ^ 0x42B5E6A2)) - 0x445B9DE) - (v76 + (2 * (X84 & 0x5C1FE95A))));
        int v85 = (st[72] ^ (((v78 + (v84 ^ 0xA3E016A5)) - (((2 * (v78 + (v84 ^ 0xA3E016A5))) + 0x42A11434) & 0xC3F87424)) + 0x34CC42C));
        st[72] = (v85 & 255);
        st[600] = ((v85 >>> 8) & 255);
        int v86 = (v84 ^ v67);
        int v87 = ((v84 ^ v67) & 255);
        int v88 = (CtxTables.t4(ctx.t20208, ((((v84^v67)>>>8)&255)^116)) ^ CtxTables.t4(ctx.t13328, (((v80>>>24)&255)^52)));
        int v89 = (CtxTables.ctxb(ctx.s12000, st[1016]) ^ 77);
        int v90 = (v89 << 16);
        int v91 = (v90 ^ 0x32B761C1);
        int v92_ = (CtxTables.ctxb(ctx.s12000, st[1888]) ^ 77);
        int v92 = (v92_ << 8);
        int v93 = (CtxTables.ctxb(ctx.s12000, st[1496]) ^ 77);
        int v94 = ((v91 ^ 0x32B761C1) | v92);
        int v95 = (v94 | v93);
        int v96 = (v95 << 8);
        int v97 = (CtxTables.ctxb(ctx.s12000, st[1352]) ^ 77);
        int v98 = (v96 | v97);
        int v82_orig = v82;
        int t_v99_1 = CtxTables.t4(ctx.t15728, (((v85 >>> 16) & 255) ^ 253));
        int t_v99_2 = CtxTables.t4(ctx.t17040, (v82 ^ 241));
        int t_v99_3 = (v98 ^ 0x66D9AF56);
        int v99 = (((t_v99_1 ^ t_v99_2) ^ t_v99_3) ^ v88);
        v82 = ((st[400] ^ ((v99 >>> 16) & 255)) & 255);
        int v100 = (CtxTables.ctxb(ctx.s12000, st[1072]) ^ 77);
        int v101 = (CtxTables.ctxb(ctx.s12000, st[1792]) ^ 77);
        int v102 = (v100 << 16);
        int v103 = (v101 << 8);
        int v104 = (v102 | v103);
        int v105a = (CtxTables.ctxb(ctx.s12000, st[1400]) ^ 77);
        int v105 = (v104 | ((((0xFFFFFFFE * (v105a & 125)) + v105a) + 0x5E77297D) ^ 0x5E77297D));
        int v106 = (v105 << 8);
        int v107 = (v106 ^ 0x416E1575);
        int v108 = (CtxTables.ctxb(ctx.s12000, st[1296]) ^ 77);
        int v109 = ((v107 ^ 0x416E1575) | v108);
        int v110 = ((((CtxTables.t4(ctx.t20208, (st[600]^26)) ^ (v109 ^ 0x14D1BB74)) ^ CtxTables.t4(ctx.t15728, (((st[80]>>>16)&255)^160))) ^ CtxTables.t4(ctx.t17040, (v87^122))) ^ CtxTables.t4(ctx.t13328, (((v83>>>24)&255)^228)));
        int v111 = (((CtxTables.t4(ctx.t17040, (st[144]^224)) ^ CtxTables.t4(ctx.t15728, (((v86>>>16)&255)^58))) ^ CtxTables.t4(ctx.t13328, (((v85>>>24)&255)^131))) ^ CtxTables.t4(ctx.t20208, (st[592]^235)));
        int v112 = (((CtxTables.t4(ctx.t17040, (st[72]^31)) ^ CtxTables.t4(ctx.t20208, (st[536]^56))) ^ CtxTables.t4(ctx.t15728, (((v83>>>16)&255)^167))) ^ CtxTables.t4(ctx.t13328, (((v86>>>24)&255)^117)));
        int pt0 = (CtxTables.ctxb(ctx.s21248, (((st[376]&255)^((v99>>>24)&255))^14)) ^ 118);
        int v113 = CtxTables.ctxb(ctx.s12000, st[1240]);
        st[144] = CtxTables.ctxb(ctx.s12000, st[1472]);
        int v114 = CtxTables.ctxb(ctx.s12000, st[1600]);
        int v115 = CtxTables.ctxb(ctx.s12000, st[1904]);
        int v116 = CtxTables.ctxb(ctx.s12000, st[1920]);
        st[72] = CtxTables.ctxb(ctx.s12000, st[1376]);
        int v117 = CtxTables.ctxb(ctx.s12000, st[1856]);
        int v118 = CtxTables.ctxb(ctx.s12000, st[840]);
        int v119 = st[1896];
        int v120 = ((((((v118 ^ 77) & 255) - (2 * ((v118 ^ 77) & 96))) << 16) - 0x20A00000) ^ 0xDF600000);
        int v121 = ((((((v115 ^ 77) & 255) - (2 * ((v115 ^ 77) & 109))) << 8) - 0x7F949300) ^ 0x806B6D00);
        int v122 = (v120 | v121);
        int v123 = (v122 | (((((v116 ^ 77) & 255) - (2 * ((v116 ^ 77) & 11))) + 0x1D66910B) ^ 0x1D66910B));
        int v124 = (v123 << 8);
        int v125 = (v124 | (((((v117 ^ 77) & 255) - (2 * ((v117 ^ 77) & 62))) + 0x6BD28F3E) ^ 0x6BD28F3E));
        int v126 = ((v125 ^ 0x50E547DF) ^ v112);
        int v127 = ((((((v113 ^ 77) & 255) - (2 * ((v113 ^ 77) & 156))) << 16) - 0x33640000) ^ 0xCC9C0000);
        int v128 = (v127 ^ 0x7B9D1559);
        int v129 = ((v114 ^ 77) << 8);
        int v132 = ((v128 ^ 0x7B9D1559) | v129);
        int st48x = (st[72] ^ 77);
        int v133 = (v132 | (((st48x ^ 175) + 0x2E7F0B00) ^ 0x2E7F0BAF));
        int v134 = (v133 << 8);
        int st90x = (st[144] ^ 77);
        int v135 = (v134 | (((st90x ^ 74) + 0x58DE3E00) ^ 0x58DE3E4A));
        int v136 = ((v135 ^ 0x59F80B3) ^ v111);
        int o0 = st[120];
        byte b0 = (byte)((pt0 & 255));
        int o1 = st[560];
        byte b1 = (byte)(((CtxTables.ctxb(ctx.s21248, ((v82&255)^147)) ^ 118) & 255));
        int o2 = st[152];
        byte b2 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[280]&255)^((v99>>>8)&255))^35)) ^ 118) & 255));
        int o3 = st[528];
        byte b3 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[992]&255)^(v99&255))^44)) ^ 118) & 255));
        int o4 = st[408];
        byte b4 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[352]&255)^((v110>>>24)&255))^124)) ^ 118) & 255));
        int o5 = st[176];
        byte b5 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[392]&255)^((v110>>>16)&255))^155)) ^ 118) & 255));
        int o6 = st[432];
        byte b6 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[224]&255)^((v110>>>8)&255))^55)) ^ 118) & 255));
        int o7 = st[608];
        byte b7 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[288]&255)^(v110&255))^14)) ^ 118) & 255));
        int o8 = st[544];
        byte b8 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[256]&255)^((v126>>>24)&255))^56)) ^ 118) & 255));
        int o9 = st[344];
        byte b9 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[208]&255)^((v126>>>16)&255))^175)) ^ 118) & 255));
        int o10 = st[424];
        byte b10 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[248]&255)^((v126>>>8)&255))^203)) ^ 118) & 255));
        int o11 = st[416];
        byte b11 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[264]&255)^(v126&255))^165)) ^ 118) & 255));
        int o12 = st[448];
        byte b12 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[240]&255)^((v136>>>24)&255))^109)) ^ 118) & 255));
        int o13 = st[440];
        byte b13 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[232]&255)^((v136>>>16)&255))^213)) ^ 118) & 255));
        int o14 = st[696];
        byte b14 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[1040]&255)^((v136>>>8)&255))^12)) ^ 118) & 255));
        int o15 = st[736];
        byte b15 = (byte)(((CtxTables.ctxb(ctx.s21248, (((st[192]&255)^(v136&255))^201)) ^ 118) & 255));
        int base = min(o0, o1, o2, o3, o4, o5, o6, o7, o8, o9, o10, o11, o12, o13, o14, o15);
        int dd0 = o0 - base;
        if (dd0 < 16) {
            out16[dd0] = b0;
        }
        int dd1 = o1 - base;
        if (dd1 < 16) {
            out16[dd1] = b1;
        }
        int dd2 = o2 - base;
        if (dd2 < 16) {
            out16[dd2] = b2;
        }
        int dd3 = o3 - base;
        if (dd3 < 16) {
            out16[dd3] = b3;
        }
        int dd4 = o4 - base;
        if (dd4 < 16) {
            out16[dd4] = b4;
        }
        int dd5 = o5 - base;
        if (dd5 < 16) {
            out16[dd5] = b5;
        }
        int dd6 = o6 - base;
        if (dd6 < 16) {
            out16[dd6] = b6;
        }
        int dd7 = o7 - base;
        if (dd7 < 16) {
            out16[dd7] = b7;
        }
        int dd8 = o8 - base;
        if (dd8 < 16) {
            out16[dd8] = b8;
        }
        int dd9 = o9 - base;
        if (dd9 < 16) {
            out16[dd9] = b9;
        }
        int dd10 = o10 - base;
        if (dd10 < 16) {
            out16[dd10] = b10;
        }
        int dd11 = o11 - base;
        if (dd11 < 16) {
            out16[dd11] = b11;
        }
        int dd12 = o12 - base;
        if (dd12 < 16) {
            out16[dd12] = b12;
        }
        int dd13 = o13 - base;
        if (dd13 < 16) {
            out16[dd13] = b13;
        }
        int dd14 = o14 - base;
        if (dd14 < 16) {
            out16[dd14] = b14;
        }
        int dd15 = o15 - base;
        if (dd15 < 16) {
            out16[dd15] = b15;
        }
        st[288] = ((st[288] & 0xFFFFFF00) | (st[96] & 255));
        st[208] = ((st[208] & 0xFFFFFF00) | (st[360] & 255));
        st[256] = ((st[256] & 0xFFFFFF00) | (st[304] & 255));
        st[352] = ((st[352] & 0xFFFFFF00) | (st[568] & 255));
        st[400] = ((st[400] & 0xFFFFFF00) | (st[104] & 255));
        st[280] = ((st[280] & 0xFFFFFF00) | (st[112] & 255));
        st[248] = ((st[248] & 0xFFFFFF00) | (st[368] & 255));
        st[376] = ((st[376] & 0xFFFFFF00) | (st[88] & 255));
        st[224] = ((st[224] & 0xFFFFFF00) | (st[552] & 255));
        st[192] = ((st[192] & 0xFFFFFF00) | (st[672] & 255));
        st[232] = ((st[232] & 0xFFFFFF00) | (st[584] & 255));
        st[240] = ((st[240] & 0xFFFFFF00) | (st[1088] & 255));
        st[392] = ((st[392] & 0xFFFFFF00) | (st[512] & 255));
        st[1040] = ((st[1040] & 0xFFFFFF00) | (st[576] & 255));
        st[992] = ((st[992] & 0xFFFFFF00) | (st[336] & 255));
    }

    static final class Round1MidOut {
        int rax;
        int r11;
        int r12;
        int r13;
        int r15;
        int r8;
        int r14;
        int rbx;
        int r10;
        int rcx;
    }

    static final class Round1TailOut {
        int rdi;
        int rsi;
        int rdx;
        int rcx;
        int r8;
        int r9;
        int rax;
        int rbx;
        int r10;
        int r11;
        int r12;
        int r13;
        int r14;
        int r15;
    }

    static final class Round2Vars {
        int[] cp12;
        int v171;
        int v187;
        int v189;
    }

}
