import { z } from "zod";

/** 화면에 보내는 값. name 이 null 이면 익명이다. */
export const ZSupporter = z.object({ name: z.string().nullable(), date: z.string() });
export type Supporter = z.infer<typeof ZSupporter>;

export const ZSupportersResponse = z.object({ data: z.object({ supporters: z.array(ZSupporter) }) });
