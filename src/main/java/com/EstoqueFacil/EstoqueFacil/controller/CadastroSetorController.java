package com.EstoqueFacil.EstoqueFacil.controller;

import com.EstoqueFacil.EstoqueFacil.model.Endereco;
import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.Setor;
import com.EstoqueFacil.EstoqueFacil.model.TipoSetor;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioRepository;
import com.EstoqueFacil.EstoqueFacil.service.SetorService;
import com.EstoqueFacil.EstoqueFacil.utils.AuthUtil;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.NoSuchElementException;

@Controller
@RequestMapping("/gerenciar-setores")
public class CadastroSetorController {

    private final SetorService setorService;
    private final FuncionarioRepository funcionarioRepository;
    private final AuthUtil authUtil;

    public CadastroSetorController(SetorService setorService,
                                   FuncionarioRepository funcionarioRepository,
                                   AuthUtil authUtil) {
        this.setorService = setorService;
        this.funcionarioRepository = funcionarioRepository;
        this.authUtil = authUtil;
    }

    @GetMapping
    public String telaSetores(Model model) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        model.addAttribute("setores", setorService.buscarTodosSetores());
        model.addAttribute("tiposSetor", TipoSetor.values());
        model.addAttribute("faltamSetoresPadrao", setorService.faltamSetoresPadrao());

        return "telas-gerente/gerenciar-setores";
    }

    @PostMapping
    public String cadastrarSetor(
            @RequestParam String nomeSetor,
            @RequestParam int capacidade,
            @RequestParam(required = false) TipoSetor tipoSetor,
            @RequestParam String cep,
            @RequestParam String rua,
            @RequestParam(required = false) String numero,
            @RequestParam String bairro,
            @RequestParam String cidade,
            @RequestParam String estado,
            RedirectAttributes redirectAttributes
    ) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        try {
            Endereco endereco = new Endereco();
            endereco.setCep(cep);
            endereco.setRua(rua);
            endereco.setNumeroCasa(numero != null ? numero.trim() : "");
            endereco.setBairro(bairro);
            endereco.setCidade(cidade);
            endereco.setEstado(estado.trim().toUpperCase());

            Setor setor = new Setor();
            setor.setNomeSetor(nomeSetor);
            setor.setCapacidade(capacidade);
            setor.setTipoSetor(tipoSetor != null ? tipoSetor : TipoSetor.SETOR_GERAL);
            setor.setEndereco(endereco);

            setorService.cadastrarSetor(setor);
            redirectAttributes.addFlashAttribute("sucesso", "Setor '" + setor.getNomeSetor() + "' cadastrado com sucesso.");
        } catch (ErroDePreenchimentoInvalidoException e) {
            redirectAttributes.addFlashAttribute("erro", e.getMessage());
        } catch (DataIntegrityViolationException e) {
            redirectAttributes.addFlashAttribute("erro", "Já existe um setor cadastrado com esse nome.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("erro", "Não foi possível cadastrar o setor. Verifique os dados informados.");
        }

        return "redirect:/gerenciar-setores";
    }

    @PostMapping("/padrao")
    public String gerarSetoresPadrao(RedirectAttributes redirectAttributes) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        try {
            String cpfLogado = authUtil.getCpfLogado();
            Endereco enderecoBase = funcionarioRepository.findByCpf(cpfLogado)
                    .map(Funcionario::getEndereco)
                    .orElse(null);

            List<Setor> criados = setorService.criarSetoresPadrao(enderecoBase);

            if (criados.isEmpty()) {
                redirectAttributes.addFlashAttribute("sucesso", "Todos os setores padrão já estão cadastrados.");
            } else {
                redirectAttributes.addFlashAttribute(
                        "sucesso",
                        criados.size() + " setor(es) padrão criado(s) automaticamente com sucesso."
                );
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("erro", "Não foi possível gerar os setores padrão automaticamente.");
        }

        return "redirect:/gerenciar-setores";
    }

    @PostMapping("/deletar/{id}")
    public String deletarSetor(@PathVariable Integer id, RedirectAttributes redirectAttributes) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        try {
            setorService.deletarSetorPorId(id);
            redirectAttributes.addFlashAttribute("sucesso", "Setor excluído com sucesso.");
        } catch (NoSuchElementException e) {
            redirectAttributes.addFlashAttribute("erro", e.getMessage());
        } catch (DataIntegrityViolationException e) {
            redirectAttributes.addFlashAttribute(
                    "erro",
                    "Não é possível excluir este setor pois existem funcionários ou requisições vinculados a ele."
            );
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("erro", "Não foi possível excluir o setor.");
        }

        return "redirect:/gerenciar-setores";
    }
}
