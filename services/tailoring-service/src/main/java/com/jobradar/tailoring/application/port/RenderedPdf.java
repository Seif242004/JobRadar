package com.jobradar.tailoring.application.port;

/**
 * @param bytes    the PDF
 * @param pages    its page count; the page-fit loop keeps shrinking the CV until this is 1
 * @param renderer which renderer produced it ({@code typst} or {@code pdfbox}), stored with the version
 */
public record RenderedPdf(byte[] bytes, int pages, String renderer) {}
